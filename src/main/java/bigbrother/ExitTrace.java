package bigbrother;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.function.Supplier;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.*;
import java.util.regex.Pattern;
import org.mozilla.javascript.EvaluatorException;

/** Host bridge. Only the daemon writer touches the observer pipe. */
public final class ExitTrace extends Handler {
    private static final Logger RUNTIME = Logger.getLogger("java.lang.Runtime");
    private static final Logger PROCESSES = Logger.getLogger("java.lang.ProcessBuilder");
    // Match the level column of a timestamped JVM log, never words in the message.
    private static final Pattern STDOUT_HEADER = Pattern.compile(
            "\\d{4}-\\d{2}-\\d{2}[ T]\\d{2}:\\d{2}:\\d{2}(?:[.,]\\d+)?(?:Z|[+-]\\d{2}:?\\d{2}| [A-Z]{2,5})?"
            + "\\h+\\[([^\\]\\r\\n]+)\\]\\h+(TRACE|DEBUG|INFO|WARN|ERROR)\\h+");
    private static final Pattern EXIT = Pattern.compile("Runtime\\.exit\\(\\) called with status:\\s*(-?\\d+)");
    private static final Pattern SPAWN = Pattern.compile("ProcessBuilder.start\\(\\): pid:\\s*(\\d+),.*", Pattern.DOTALL);
    private static final Gson JSON = new Gson();
    private static final StackWalker STACK = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private record Target(String runtimeId, String name) {}
    private record Run(String id, String runtimeId, String instance, Supplier<StackTraceElement> location, long started) {
        long elapsedMillis() { return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started); }
    }
    private static final Map<ClassLoader,String> runtimes = new WeakHashMap<>();
    private static final Map<ClassLoader,Target> targets = Collections.synchronizedMap(new WeakHashMap<>());
    private static final ThreadLocal<Run> run = new ThreadLocal<>();
    private static volatile ExitTrace active;
    private static final List<HostBlock> companions = new CopyOnWriteArrayList<>();
    private static final Set<ClassLoader> sampled = Collections.newSetFromMap(new WeakHashMap<>());

    private static void notifyBlocks(java.util.function.Consumer<HostBlock> action) {
        for (var block : companions) {
            try { action.accept(block); }
            catch (RuntimeException | LinkageError ex) {
                companions.remove(block);
                report("host-block-error","block",block.getClass().getName(),"error",ex.toString());
            }
        }
    }

    public static void classDefined(Class<?> type) {
        if (companions.isEmpty()) return;
        ClassLoader loader = type.getClassLoader();
        Target target = targets.get(loader);
        if (target == null) return;
        synchronized (sampled) { if (!sampled.add(loader)) return; }
        notifyBlocks(block -> block.loaderSample(target.runtimeId(),target.name(),type));
    }
    private final BlockingQueue<Packet> pending;
    private final String delivery;
    private final int reserve;
    private volatile boolean stopping;
    private final Map<String,JsonObject> liveWatches = new LinkedHashMap<>();
    private final AtomicLong dropped = new AtomicLong();
    private volatile boolean connected = true;
    private record Packet(JsonObject data, CountDownLatch flushed) {}

    private ExitTrace(Process observer, Policy policy, ProcessBuilder launcher, Path file) {
        pending = new ArrayBlockingQueue<>(policy.queueCapacity);
        reserve = Math.min(64, policy.queueCapacity / 8);
        delivery = policy.delivery;
        var writer = new Thread(() -> {
            try {
                pump(observer, policy.restartObserver, null);
                if (!policy.restartObserver || stopping || !observer.waitFor(1, TimeUnit.SECONDS)) return;
                Path next = Files.createTempFile(file.toAbsolutePath().getParent(),
                        "session-" + ProcessHandle.current().pid() + "-", ".jsonl");
                var command = launcher.command();
                command.set(command.size() - 2, next.toString());
                if (!stopping) pump(launcher.start(), false, file);
            } catch (IOException | InterruptedException ex) {
                System.err.println("BigBrother disconnected: " + ex);
            } finally {
                connected = false;
                liveWatches.clear();
                pending.clear();
            }
        }, "BigBrother-writer");
        writer.setDaemon(true);
        writer.start();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            stopping = true;
            offer(null, true);
        }, "BigBrother-drain"));
    }

    private void pump(Process observer, boolean remember, Path previous) throws InterruptedException {
        try (var pipe = observer.outputWriter(StandardCharsets.UTF_8)) {
            if (previous != null) {
                write(pipe, event("observer-restarted", "previous", previous.getFileName().toString(),
                        "possibleGap", true));
                for (var record : liveWatches.values()) write(pipe, record);
                pipe.flush();
                liveWatches.clear();
            }
            while (observer.isAlive()) {
                Packet item = pending.poll(50, TimeUnit.MILLISECONDS);
                if (item == null) continue;
                long lost = dropped.getAndSet(0);
                if (lost != 0) write(pipe, event("observations-dropped", "count", lost));
                // Drain only available records. Never wait for a batch to fill.
                for (int n = 1; ; n++) {
                    if (item.data != null) {
                        if (remember && item.data.has("watchId")) rememberWatch(item.data);
                        write(pipe, item.data);
                    }
                    if (item.flushed != null || n == 128) break;
                    var next = pending.poll();
                    if (next == null) break;
                    item = next;
                }
                pipe.flush();
                if (item.flushed != null) item.flushed.countDown();
            }
        } catch (IOException ex) {
            System.err.println("BigBrother disconnected: " + ex);
        }
    }

    private void rememberWatch(JsonObject record) {
        String id = record.get("watchId").getAsString();
        switch (record.get("event").getAsString()) {
            case "watch-bind", "watch-follow" -> liveWatches.put(id, record);
            case "watch-close", "watch-unfollow" -> liveWatches.remove(id);
        }
    }

    public static boolean connected() {
        var bridge = active;
        return bridge != null && bridge.connected;
    }

    private static void write(BufferedWriter pipe, JsonObject data) throws IOException {
        pipe.write(JSON.toJson(data));
        pipe.newLine();
    }

    private void offer(JsonObject data, boolean drain) {
        if (!connected) return;
        var latch = drain ? new CountDownLatch(1) : null;
        var packet = new Packet(data, latch);
        try {
            if (drain) {
                stopping = true;
                if (pending.offer(packet, 100, TimeUnit.MILLISECONDS)) latch.await(250, TimeUnit.MILLISECONDS);
            } else if (!pending.offer(packet)) dropped.incrementAndGet();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    public static JsonObject event(String type, Object... pairs) {
        var data = new JsonObject();
        data.addProperty("event", type);
        data.addProperty("time", Instant.now().toString());
        for (int i = 0; i < pairs.length; i += 2) {
            if (pairs[i+1] != null) data.add((String)pairs[i], JSON.toJsonTree(pairs[i+1]));
        }
        return data;
    }

    public static void report(String type, Object... pairs) {
        var bridge = active;
        if (bridge != null && bridge.connected) bridge.offer(event(type, pairs), false);
    }

    /** Opt-in backpressure for ordered bursts. Timeout or interruption counts as a drop. */
    public static void reportBounded(String type, Object... pairs) {
        var bridge = active;
        if (bridge == null || !bridge.connected) return;
        var packet = new Packet(event(type, pairs), null);
        if (bridge.pending.offer(packet)) return;
        try {
            if (bridge.delivery.equals("balanced")) {
                if (bridge.pending.offer(packet, 100, TimeUnit.MILLISECONDS)) return;
            } else if (bridge.delivery.equals("strict")) {
                while (bridge.connected && !bridge.stopping)
                    if (bridge.pending.offer(packet, 25, TimeUnit.MILLISECONDS)) return;
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        bridge.dropped.incrementAndGet();
    }

    /** For asynchronous producers only. Leave room for application-thread events. */
    public static void reportBackground(String type, Object... pairs) {
        var bridge = active;
        if (bridge == null || !bridge.connected) return;
        for (int i = 0; i < 20 && bridge.pending.remainingCapacity() < bridge.reserve; i++) {
            java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
            if (!bridge.connected) return;
        }
        bridge.offer(event(type,pairs),false);
    }

    public static synchronized void startIfEnabled() {
        ClassLoader caller = STACK.getCallerClass().getClassLoader();
        if (active != null) {
            runtime(caller);
            return;
        }
        try {
            Policy policy = Policy.load();
            if (!policy.enabled) return;
            new Retention(policy, policy.keepSuccessfulCompletions);
            if (policy.summarySeconds < 1 || policy.summarySeconds > 3600)
                throw new IllegalArgumentException("summarySeconds must be 1..3600");
            String legacy = System.getenv("ZOMBIE_BB_EXIT_TRACE_DIR");
            Path directory = Files.createDirectories(Path.of(legacy == null || legacy.isBlank() ? policy.directory : legacy));
            var host = ProcessHandle.current();
            Path file = Files.createTempFile(directory, "session-" + host.pid() + "-", ".jsonl");
            String binary = System.getProperty("os.name").startsWith("Windows") ? "java.exe" : "java";
            var classpath = new StringJoiner(File.pathSeparator).add(System.getProperty("java.class.path"));
            // Bootstrap launchers may load Core and its dependencies outside java.class.path.
            for (Class<?> dependency : List.of(ExitObserver.class, Gson.class, EvaluatorException.class)) {
                var source = dependency.getProtectionDomain().getCodeSource();
                if (source != null) classpath.add(Path.of(source.getLocation().toURI()).toString());
            }
            var packages = new ArrayList<java.net.URL>();
            for (String block : policy.observerBlocks) {
                Path dir = Path.of(block);
                Path jar = dir.resolve("block.jar");
                if (!Files.isRegularFile(jar)) {
                    System.err.println("BigBrother observer Block missing: " + jar);
                    continue;
                }
                classpath.add(jar.toAbsolutePath().toString());
                packages.add(jar.toUri().toURL());
                if (Files.isDirectory(dir.resolve("lib"))) {
                    try (var libs = Files.newDirectoryStream(dir.resolve("lib"), "*.jar")) {
                        for (var lib : libs) packages.add(lib.toUri().toURL());
                    }
                }
                classpath.add(dir.resolve("lib").toAbsolutePath() + File.separator + "*");
            }
            ProcessBuilder launcher = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", binary).toString(),
                    "-cp", classpath.toString(), ExitObserver.class.getName(),
                    Long.toString(host.pid()), host.info().startInstant().orElseThrow().toString(),
                    file.toAbsolutePath().toString(), Boolean.toString(policy.keepSuccessfulCompletions))
                    .redirectError(ProcessBuilder.Redirect.INHERIT);
            var bridge = new ExitTrace(launcher.start(), policy, launcher, file);
            for (Logger logger : List.of(RUNTIME, PROCESSES)) {
                logger.addHandler(bridge);
                if (!logger.isLoggable(Level.FINE)) logger.setLevel(Level.FINE);
            }
            active = bridge;
            runtime(caller);
            ErrorStream.install();
            Behavior.start(policy, file.toAbsolutePath());
            if (!packages.isEmpty()) {
                var loader = new java.net.URLClassLoader(packages.toArray(java.net.URL[]::new), HostBlock.class.getClassLoader());
                try {
                    for (var block : ServiceLoader.load(HostBlock.class, loader)) {
                        try { block.start(policy); companions.add(block); }
                        catch (Exception | LinkageError ex) { report("host-block-error","error",ex.toString()); }
                    }
                } catch (ServiceConfigurationError ex) { report("host-block-error","error",ex.toString()); }
            }
        } catch (Exception ex) {
            System.err.println("BigBrother unavailable: " + ex);
        }
    }

    private static synchronized String runtime(ClassLoader loader) {
        String id = runtimes.get(loader);
        if (id != null) return id;
        id = UUID.randomUUID().toString();
        runtimes.put(loader, id);
        Target parent = targets.get(loader);
        report("zombie-runtime", "runtimeId", id, "pid", ProcessHandle.current().pid(),
                "parentRuntimeId", parent == null ? null : parent.runtimeId(),
                "parentInstance", parent == null ? null : parent.name());
        return id;
    }

    public static void activity(String event, ClassLoader loader, Object... fields) {
        if (active == null) return;
        var target = loader == null ? callingTarget() : targets.get(loader);
        var data = event(event, fields);
        if (target != null) {
            data.addProperty("runtimeId",target.runtimeId());
            data.addProperty("instance",target.name());
        }
        Run current = run.get();
        if (current != null) {
            data.addProperty("runId",current.id());
            data.addProperty("scriptInstance",current.instance());
            data.addProperty("scriptRuntimeId",current.runtimeId());
            if (target == null) {
                data.addProperty("runtimeId",current.runtimeId());
                data.addProperty("instance",current.instance());
            }
        }
        if (!data.has("threadId")) data.addProperty("threadId",Thread.currentThread().threadId());
        if (!data.has("thread")) data.addProperty("thread",Thread.currentThread().getName());
        active.offer(data,false);
    }

    public static void reflected(ClassLoader loader, String operation, java.lang.reflect.Member member) {
        if (Behavior.enabled("reflection")) activity("reflection",loader,"operation",operation,
                "class",member.getDeclaringClass().getName(),"method",member.getName());
    }

    public static void transformed(ClassLoader loader, String name, Object transformer, int before, int after) {
        if (Behavior.enabled("bytecode")) activity("transformation",loader,"class",name.replace('/','.'),
                "transformer",transformer.getClass().getName(),"beforeBytes",before,"afterBytes",after);
    }

    public static void targetCreated(String instance, ClassLoader loader) {
        if (active == null) return;
        String id = runtime(STACK.getCallerClass().getClassLoader());
        targets.put(loader, new Target(id, instance));
        report("target-created", "runtimeId", id, "instance", instance);
    }

    // Nested frames forward stdout through one another. Keep their GUI listeners
    // intact while recording only the outermost capture in the shared observer.
    private static final ThreadLocal<Boolean> forwardingStdout = new ThreadLocal<>();

    public static void forwardStdout(PrintStream stream, String text) {
        if (active == null || Boolean.TRUE.equals(forwardingStdout.get())) {
            stream.println(text);
            return;
        }
        forwardingStdout.set(true);
        try { stream.println(text); }
        finally { forwardingStdout.remove(); }
    }

    private static Target callingTarget() {
        return STACK.walk(frames -> frames
                .map(frame -> targets.get(frame.getDeclaringClass().getClassLoader()))
                .filter(Objects::nonNull).findFirst().orElse(null));
    }

    public static void consoleMessage(String instance, String source, String level, String text, boolean stdout) {
        if (active == null || !active.connected || (stdout && source.equals("system") && Boolean.TRUE.equals(forwardingStdout.get()))) return;
        Thread writer = Thread.currentThread();
        Run current = run.get();
        String busRuntime = runtime(STACK.getCallerClass().getClassLoader());
        String origin = busRuntime;
        String loggedThread = null;
        int headerEnd = 0;
        if (stdout) {
            var header = STDOUT_HEADER.matcher(text);
            if (header.lookingAt()) {
                loggedThread = header.group(1);
                headerEnd = header.end();
                level = header.group(2);
            }
            // Swing can inherit the last launched target's context loader.
            // Require a target frame on the actual write stack.
            origin = null;
            if (current == null) {
                Target target = callingTarget();
                if (target != null) {
                    origin = target.runtimeId();
                    instance = target.name();
                }
            }
        }
        if (current != null) {
            origin = current.runtimeId();
            if (instance == null) instance = current.instance();
        }
        String logger = null;
        if (loggedThread != null) {
            int separator = text.indexOf(" - ", headerEnd);
            if (separator > headerEnd) logger = text.substring(headerEnd,separator).trim();
        }
        var header = SessionReport.EXCEPTION.matcher(text.stripLeading());
        String exception = header.find() ? header.group(1) : null;
        String disposition = text.contains("A fatal error has been detected by the Java Runtime Environment")
                ? "fatal" : exception == null ? null : text.startsWith("Exception in thread ") ? "uncaught" : "logged";
        report("console-message", "class",logger, "exceptionType",exception, "disposition",disposition, "runtimeId", origin, "busRuntimeId", busRuntime,
                "runId", current == null ? null : current.id(), "instance", instance,
                "thread", writer.getName(), "threadId", writer.threadId(), "loggedThread", loggedThread,
                "source", source, "level", level, "text", text);
    }

    public static void blockAttached(String type, Object... pairs) {
        if (active == null) return;
        var data = event(type, pairs);
        data.addProperty("runtimeId", runtime(STACK.getCallerClass().getClassLoader()));
        active.offer(data, false);
    }

    public static void scriptStarted(String instance, String script, String source, Supplier<StackTraceElement> location) {
        if (active == null) return;
        String runtimeId = runtime(STACK.getCallerClass().getClassLoader());
        var current = new Run(UUID.randomUUID().toString(), runtimeId, instance, location, System.nanoTime());
        run.set(current);
        String digest;
        try {
            digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
        report("script-started", "instance", instance, "script", script, "runId", current.id(),
                "runtimeId", runtimeId, "sourceSha256", digest,
                "threadId", Thread.currentThread().threadId(), "thread", Thread.currentThread().getName());
        notifyBlocks(block -> block.scriptScope(runtimeId,instance,current.id(),true));
    }

    public static void scriptEnded(String instance, String script, String outcome, Throwable failure) {
        scriptEnded(instance, script, outcome, failure, null, 0);
    }

    public static void scriptEnded(String instance, String script, String outcome, Throwable failure,
                                   String failureSource, int line) {
        try {
            Run current = run.get();
            if (current == null) return;
            notifyBlocks(block -> block.scriptScope(current.runtimeId(),current.instance(),current.id(),false));
            report("script-ended", "threadId", Thread.currentThread().threadId(), "instance", instance, "script", script, "runId", current.id(), "runtimeId", current.runtimeId(),
                    "outcome", outcome, "durationMs", current.elapsedMillis(),
                    "disposition", failure == null ? null : "caught", "failureSource", failureSource, "line", line > 0 ? line : null, "exceptionType", failure == null ? null : failure.getClass().getName());
        } finally { run.remove(); }
    }

    @Override public void publish(LogRecord record) {
        if (!connected || record.getThrown() == null || record.getMessage() == null) return;
        try {
            if (PROCESSES.getName().equals(record.getLoggerName())) {
                if (!Behavior.enabled("process")) return;
                var spawn = SPAWN.matcher(record.getMessage());
                if (!spawn.matches()) return;
                long pid = Long.parseLong(spawn.group(1));
                Target target = callingTarget();
                String start = ProcessHandle.of(pid).flatMap(p -> p.info().startInstant()).map(Instant::toString).orElse(null);
                report("process-origin", "pid", pid, "started", start, "instance", target == null ? null : target.name(),
                        "runtimeId", target == null ? null : target.runtimeId());
                return;
            }
            var exit = EXIT.matcher(record.getMessage());
            if (!exit.matches() || !STACK.walk(frames -> frames.anyMatch(f ->
                    f.getDeclaringClass() == Runtime.class && f.getMethodName().equals("exit")))) return;
            Run current = run.get();
            var caller = current == null ? null : current.location().get();
            offer(event("exit-request", "requestedStatus", Integer.parseInt(exit.group(1)), "runId", current == null ? null : current.id(),
                    "runtimeId", current == null ? null : current.runtimeId(), "instance", current == null ? null : current.instance(),
                    "durationMs", current == null ? null : current.elapsedMillis(),
                    "thread", Thread.currentThread().getName(), "script", caller == null ? null : caller.getFileName(),
                    "line", caller == null || caller.getLineNumber() < 1 ? null : caller.getLineNumber()), true);
        } catch (RuntimeException ex) { System.err.println("BigBrother missed observation: " + ex); }
    }

    @Override public void flush() {}
    @Override public void close() {}
}



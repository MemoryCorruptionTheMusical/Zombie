package bigbrother;

import com.google.gson.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

public final class ExitObserver {
    private record Child(long parentPid, String started) {}
    private final BufferedWriter log;
    private final TimelineWorker timeline;
    private int buffered;
    private final Map<ProcessHandle, Child> children = new HashMap<>();
    private final ProcessHandle self = ProcessHandle.current();
    private final Optional<ProcessHandle> host;
    private final Retention retention;
    private final long pid;
    private final Repeats repeats;
    private final SessionReport report;
    private final boolean trackProcesses;

    private ExitObserver(BufferedWriter log, TimelineWorker timeline, Policy policy, String[] args) {
        this.timeline = timeline;
        trackProcesses = policy.behavior.contains("process");
        report = policy.sessionReport ? new SessionReport(Path.of(args[2])) : null;
        repeats = new Repeats(policy.summarySeconds, this::emit);
        this.log = log;
        pid = Long.parseLong(args[0]);
        Instant started = Instant.parse(args[1]);
        host = ProcessHandle.of(pid).filter(p -> p.info().startInstant().filter(started::equals).isPresent());
        retention = new Retention(policy, Boolean.parseBoolean(args[3]));
    }

    private synchronized void save(JsonObject record) throws IOException {
        boolean gone = "host-gone".equals(Filters.field(record,"event"));
        if (gone) repeats.flush(true);
        String action = retention.action(record);
        if (action.equals("discard")) return;
        var stored = action.equals("hash") ? Retention.hash(record) : record;
        if (report != null) report.accept(stored);
        if (action.equals("summarize") && !"repeat".equals(Filters.field(record,"event"))
                && !repeats.first(stored)) return;
        log.write(stored.toString());
        log.newLine();
        if (!"field-write".equals(Filters.field(record,"event")) || ++buffered >= 128) {
            log.flush();
            buffered = 0;
        }
        timeline.accept(stored);
        if (gone && report != null) report.write();
    }

    private synchronized void flushIdle() throws IOException {
        if (buffered > 0) {
            log.flush();
            buffered = 0;
        }
    }

    private void emit(JsonObject record) {
        try { save(record); }
        catch (IOException ex) { throw new UncheckedIOException(ex); }
    }

    // The observer can itself keep the host's Windows console alive.
    private boolean sharedConsole(ProcessHandle child) {
        String windows = System.getenv("SystemRoot");
        if (windows == null || !System.getProperty("os.name").startsWith("Windows")) return false;
        String console = Path.of(windows, "System32", "conhost.exe").toString();
        return child.info().command().filter(console::equalsIgnoreCase).isPresent();
    }

    private synchronized void scan() throws IOException {
        repeats.flush(false);
        if (!trackProcesses) return;
        var parents = new ArrayList<>(children.keySet());
        host.ifPresent(parents::add);
        for (var parent : parents) {
            if (!parent.isAlive()) continue;
            try (var stream = parent.children()) {
                for (var child : stream.toList()) {
                    if (child.equals(self) || children.containsKey(child)) continue;
                    String started = child.info().startInstant().map(Instant::toString).orElse(null);
                    children.put(child, new Child(parent.pid(), started));
                    save(ExitTrace.event("process-seen", "pid", child.pid(), "parentPid", parent.pid(), "started", started));
                }
            }
        }
        for (var it = children.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            if (!entry.getKey().isAlive()) {
                Child child = entry.getValue();
                save(ExitTrace.event("process-gone", "pid", entry.getKey().pid(),
                        "parentPid", child.parentPid(), "started", child.started(),
                        "durationMs", child.started() == null ? null :
                                java.time.Duration.between(Instant.parse(child.started()), Instant.now()).toMillis()));
                it.remove();
            }
        }
    }

    private void observe(String start) throws Exception {
        save(ExitTrace.event("observing", "hostPid", pid, "hostStarted", start, "observerPid", self.pid()));
        var poll = Executors.newSingleThreadScheduledExecutor();
        var blocks = new ArrayList<ObserverBlock>();
        try (var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            var providers = ServiceLoader.load(ObserverBlock.class).iterator();
            while (true) {
                try {
                    if (!providers.hasNext()) break;
                    var block = providers.next();
                    block.start(pid, this::emit);
                    blocks.add(block);
                } catch (RuntimeException | LinkageError | ServiceConfigurationError ex) {
                    save(ExitTrace.event("observer-block-error", "error", ex.toString()));
                }
            }
            poll.scheduleWithFixedDelay(() -> {
                try { scan(); flushIdle(); } catch (Exception ex) { System.err.println("BigBrother process scan: " + ex); }
            }, 0, 100, TimeUnit.MILLISECONDS);
            String line;
            while ((line = input.readLine()) != null) {
                var record = JsonParser.parseString(line).getAsJsonObject();
                save(record);
                for (var block : blocks) {
                    try { block.accept(record); }
                    catch (RuntimeException | LinkageError ex) {
                        save(ExitTrace.event("observer-block-error", "error", ex.toString()));
                    }
                }
            }
            if (host.isPresent() && host.get().isAlive()) host.get().onExit().join();
            save(ExitTrace.event("host-gone", "hostPid", pid));
            while (true) {
                scan();
                synchronized (this) { if (children.keySet().stream().allMatch(this::sharedConsole)) break; }
                Thread.sleep(100);
            }
        } finally {
            poll.shutdownNow();
            for (var block : blocks) {
                try { block.close(); }
                catch (RuntimeException ex) { System.err.println(ex); }
            }
            poll.awaitTermination(2, TimeUnit.SECONDS);
            synchronized (this) {
                repeats.flush(true);
                if (report != null) report.write();
            }
        }
    }

    public static void main(String[] args) throws Exception {
        var policy = Policy.load();
        Path path = Path.of(args[2]);
        AutoUpload.retryPending(policy);
        try (var log = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
             var human = new Timeline(path, policy);
             var timeline = new TimelineWorker(human, policy)) {
            new ExitObserver(log, timeline, policy, args).observe(args[1]);
        }
        // Upload only a normally completed observation after all artifacts are closed.
        // An observer exception or interrupted shutdown may have left partial evidence.
        AutoUpload.afterSession(policy, path);
    }
}

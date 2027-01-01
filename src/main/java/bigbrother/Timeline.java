package bigbrother;

import com.google.gson.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.regex.Pattern;

/** A live, optional view of records that already passed retention. */
final class Timeline implements AutoCloseable {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneOffset.UTC);
    private final Map<String, String> runtimes = new HashMap<>();
    private final CausalTimeline causal = new CausalTimeline();
    private final DuplicateThrows duplicates = new DuplicateThrows();
    private long lineNumber;
    private Path humanPath;
    private BufferedWriter out;
    private int returned, failed, stopped, warnings, errors;
    private long lost;

    private Filters humanExceptions;
    private record OriginKey(String runtime, String instance, String run, String task, String thread,
                             String threadId, String loader, String type) {}
    private static final long WINDOW_NANOS = 500_000_000L;
    private static final class Pending {
        final JsonObject first;
        final OriginKey key;
        final boolean deduplicate;
        final Instant start;
        final long opened = System.nanoTime();
        int count = 1;

        Pending(JsonObject event, OriginKey key, boolean deduplicate, Instant start) {
            this.first = event.deepCopy();
            this.key = key;
            this.deduplicate = deduplicate;
            this.start = start;
        }

        boolean includes(Instant at) {
            return !at.isBefore(start) && at.isBefore(start.plusNanos(WINDOW_NANOS));
        }
    }

    // Leave a summary at the position of its first event. Later rows wait behind
    // it so stack traces, causal links and exact-dedup line numbers stay ordered.
    private final Deque<Pending> pending = new ArrayDeque<>();
    private final Map<OriginKey,Pending> bursts = new HashMap<>();

    Timeline(Path json, Policy policy) {
        if (!policy.humanLog) return;
        try {
            humanExceptions = new Filters(policy.humanExceptionFilters, Set.of("keep","summarize","deduplicate"));
        } catch (RuntimeException ex) {
            System.err.println("Invalid humanExceptionFilters, showing all throws: " + ex);
        }
        try {
            String name = json.getFileName().toString().replaceFirst("[.]jsonl$", "");
            humanPath = json.resolveSibling(name + ".log");
            out = Files.newBufferedWriter(humanPath, StandardOpenOption.CREATE_NEW);
        } catch (IOException ex) {
            System.err.println("BigBrother timeline unavailable: " + ex);
        }
    }

    private static String get(JsonObject e, String key) {
        var value = e.get(key);
        return value == null || value.isJsonNull() ? "" : value.isJsonPrimitive() ? value.getAsString() : value.toString();
    }

    private static String shortId(String id) {
        return id.substring(0, Math.min(8, id.length()));
    }

    private static String location(JsonObject e) {
        String file = e.has("failureSource") ? get(e, "failureSource") : get(e, "script");
        return file + (e.has("line") ? ":" + get(e, "line") : "");
    }

    private String describe(JsonObject e, String kind) {
        if (e.has("sha256")) return kind + "  [hashed]";
        String pid = get(e, "pid");
        String elapsed = e.has("durationMs") ? "  (" + get(e, "durationMs") + " ms)" : "";
        return switch (kind) {
            case "access-denied" -> get(e, "operation") + " denied on " + get(e, "destination")
                    + " at " + get(e, "location") + " [" + get(e, "thread") + "]";
            case "observing" -> "BigBrother " + get(e, "observerPid") + " watching JVM " + get(e, "hostPid")
                    + "  |  " + get(e, "time").substring(0, 10) + " UTC";
            case "zombie-runtime" -> e.has("parentRuntimeId")
                    ? "Loaded by " + runtimes.getOrDefault(get(e, "parentRuntimeId"), "?") + " / " + get(e, "parentInstance")
                    : "Zombie started in JVM " + pid;
            case "target-created" -> "Target created";
            case "block-attach" -> get(e, "block") + "  " + get(e, "status") + " " + get(e, "exceptionType");
            case "script-started" -> "Running " + get(e, "script") + "  [" + shortId(get(e, "sourceSha256")) + "]";
            case "script-ended" -> {
                String outcome = get(e, "outcome");
                switch (outcome) {
                    case "returned" -> returned++;
                    case "stopped" -> stopped++;
                    case "threw" -> failed++;
                }
                yield location(e) + " " + outcome + elapsed + "  " + get(e, "exceptionType");
            }
            case "console-message" -> {
                String level = get(e, "level");
                String source = get(e, "source");
                String label = level.equalsIgnoreCase(source) ? level : level + " / " + source;
                String writer = get(e, "thread");
                if (!writer.isEmpty() && !writer.equals(get(e, "loggedThread")))
                    label += " [" + writer + "]";
                yield label + "  ";
            }
            case "exit-request" -> "EXIT requested " + get(e, "requestedStatus") + "  " + location(e) + elapsed;
            case "task-captured", "task-started", "task-rejected", "task-threw", "task-returned" ->
                    "Task #" + shortId(get(e,"taskId")) + " " + kind.substring(5)
                    + "  [" + get(e,"thread") + " #" + get(e,"threadId") + "]"
                    + (e.has("parentTaskId") ? " inside #" + shortId(get(e,"parentTaskId")) : "");
            case "loader-bound" -> "Loader " + get(e,"loaderId") + " identified by " + get(e,"class");
            case "exception-thrown" -> "THROW " + get(e,"exceptionType") + "  " + get(e,"text")
                    + (e.has("class") ? " at " + get(e,"class") + "." + get(e,"method") + ":" + get(e,"line") : "")
                    + " [" + get(e,"thread") + " #" + get(e,"threadId") + "]"
                    + (e.has("loaderId") ? " loader " + get(e,"loaderId") : "")
                    + (e.has("taskId") ? " task #" + shortId(get(e,"taskId")) : "")
                    + (e.has("scriptInstance") && !get(e,"scriptInstance").equals(get(e,"instance"))
                            ? " from " + get(e,"scriptInstance") : "");
            case "process-origin" -> "Launched PID " + pid;
            case "process-seen", "process-gone" -> "PID " + pid + (kind.equals("process-seen") ? " observed" : " gone")
                    + "  (parent " + get(e, "parentPid") + ")" + (e.has("durationMs") ? " ~" + get(e,"durationMs") + "ms" : "");
            case "observations-dropped" -> {
                lost += e.get("count").getAsLong();
                yield "WARNING  Dropped " + get(e, "count") + " observations";
            }
            case "repeat" -> {
                int count = e.get("count").getAsInt();
                if (get(e,"level").equals("WARN")) warnings += count - 1;
                if (get(e,"level").equals("ERROR")) errors += count - 1;
                yield "REPEAT  " + get(e,"originalEvent") + "  " + count + " total  "
                        + get(e,"first") + " to " + get(e,"last") + (e.has("perSecond") ? String.format(Locale.ROOT, "  %.1f/s", e.get("perSecond").getAsDouble()) : "");
            }
            case "host-gone" -> "JVM " + get(e, "hostPid") + " gone  |  Recorded scripts: " + returned + " returned, "
                    + failed + " failed, " + stopped + " stopped  |  WARN " + warnings + "  ERROR "
                    + errors + "  |  Reported drops: " + lost;
            default -> {
                var details = new StringJoiner("  ");
                for (String key : e.keySet()) {
                    if (!Set.of("event","time","instance","runtimeId","runId","watchId","summaryId").contains(key))
                        details.add(key + "=" + get(e, key));
                }
                yield kind + "  " + details;
            }
        };
    }

    private static final Pattern FRAME = Pattern.compile(
            "^\\h*at\\h+(?:[^\\s(]*/)?([^/\\s(]+)\\.[^./\\s(]+\\([^()\\r\\n]*\\)\\h*$");
    private static final Pattern PLATFORM = Pattern.compile("^(?:java|javax|jdk|sun|com\\.sun)\\.");
    private record Origin(String runtime, String bus, String instance, String run, String thread,
                          String threadId, String loggerThread, String source, String level) {}
    private Origin chain;
    private boolean leadingJava;
    private String lastFrame;
    private int omitted;
    private long lastActivity;

    private void line(String text) throws IOException {
        out.write(text.replace("\r", "\\r").replace("\n", "\\n").replace("\u001b", "\\e"));
        out.newLine();
        lineNumber++;
    }

    private void finishChain() throws IOException {
        if (lastFrame != null) {
            if (omitted > 0) line("    ... " + omitted + (omitted == 1 ? " frame" : " frames") + " omitted");
            line(lastFrame);
        }
        chain = null;
        lastFrame = null;
        omitted = 0;
    }

    private void console(JsonObject e, String prefix, String description) throws IOException {
        var origin = new Origin(get(e, "runtimeId"), get(e, "busRuntimeId"), get(e, "instance"),
                get(e, "runId"), get(e, "thread"), get(e, "threadId"), get(e, "loggedThread"),
                get(e, "source"), get(e, "level"));
        if (!origin.equals(chain)) finishChain();
        String text = get(e, "text");
        String header = prefix + description;
        for (String part : text.split("\\R", -1)) {
            var frame = FRAME.matcher(part);
            if (!frame.matches()) {
                finishChain();
                line(header + part);
                continue;
            }
            lastActivity = System.nanoTime();
            if (chain == null || leadingJava) {
                line(chain == null ? header + part.stripLeading() : "    " + part.stripLeading());
                chain = origin;
                leadingJava = PLATFORM.matcher(frame.group(1)).find();
            } else {
                // Only the newest frame can still turn out to be the last call.
                if (lastFrame != null) omitted++;
                lastFrame = "    " + part.stripLeading();
            }
        }
    }

    private void drain(boolean all) throws IOException {
        boolean wrote = false;
        while (!pending.isEmpty()) {
            Pending item = pending.peek();
            if (item.key != null && bursts.get(item.key) == item) {
                if (!all && pending.size() < 4096 && bursts.size() < 128
                        && System.nanoTime() - item.opened < WINDOW_NANOS) break;
                bursts.remove(item.key);
            }
            pending.remove();
            String summary = null;
            if (item.count > 1) {
                var e = item.first;
                String sample = get(e,"text");
                if (sample.length() > 78) sample = sample.substring(0,75) + "...";
                summary = item.count + "x " + get(e,"exceptionType") + "  [" + get(e,"thread")
                        + " #" + get(e,"threadId") + "]" + (sample.isBlank() ? "" : "  first: " + sample);
            }
            display(item.first,item.deduplicate,summary);
            wrote = true;
        }
        if (wrote) out.flush();
    }

    private void display(JsonObject e, boolean deduplicate, String summary) throws IOException {
        if (deduplicate) {
            finishChain();
            if (duplicates.duplicate(e,lineNumber+1)) return;
        }
        render(e,summary);
    }

    synchronized void flushIdle() throws IOException {
        if (out == null) return;
        drain(false);
        out.flush();
        if (pending.isEmpty() && chain != null && System.nanoTime() - lastActivity >= WINDOW_NANOS) {
            finishChain();
            out.flush();
        }
    }

    synchronized void write(JsonObject e) {
        if (out == null) return;
        try {
            String kind = get(e,"event");
            String action = humanExceptions != null && !e.has("sha256") && !e.has("summaryId")
                    && "exception-thrown".equals(kind) ? humanExceptions.match(e) : null;
            drain("host-gone".equals(kind));
            if ("summarize".equals(action)) {
                Instant at;
                try { at = Instant.parse(get(e,"observedAt")); }
                catch (DateTimeException ex) { at = Instant.parse(get(e,"time")); }
                var key = new OriginKey(get(e,"runtimeId"),get(e,"instance"),get(e,"runId"),get(e,"taskId"),
                        get(e,"thread"),get(e,"threadId"),get(e,"loaderId"),get(e,"exceptionType"));
                var burst = bursts.get(key);
                if (burst != null && burst.includes(at)) {
                    burst.count++;
                } else {
                    var item = new Pending(e,key,false,at);
                    bursts.put(key,item);
                    pending.add(item);
                    drain(false);
                }
            } else if (!pending.isEmpty()) {
                pending.add(new Pending(e,null,"deduplicate".equals(action),null));
            } else {
                display(e,"deduplicate".equals(action),null);
                if (!"field-write".equals(kind)) out.flush();
            }
        } catch (IOException ex) {
            System.err.println("BigBrother timeline stopped: " + ex);
            close();
        } catch (RuntimeException ex) {
            System.err.println("BigBrother could not format event: " + ex.getClass().getSimpleName());
        }
    }

    private String lastDenial;
    private void render(JsonObject e, String summary) throws IOException {
        String kind = get(e, "event");
        boolean plainConsole = kind.equals("console-message") && !e.has("sha256");
        if (!plainConsole) finishChain();
        if (kind.equals("console-message")) {
            if (get(e, "level").equals("WARN")) warnings++;
            if (get(e, "level").equals("ERROR")) errors++;
        }
        // Collapse only an immediately repeated UI notice. Keep both JSONL records.
        String previous = lastDenial;
        lastDenial = null;
        if (kind.equals("access-denied") && !e.has("sha256")) {
            lastDenial = get(e,"threadId") + "/" + get(e,"instance") + "/" + get(e,"operation")
                    + " denied on " + get(e,"destination") + " at " + get(e,"location");
        } else if (previous != null && plainConsole && get(e,"source").equals("Perimeter")
                && get(e,"level").equals("WARN")
                && previous.equals(get(e,"threadId") + "/" + get(e,"instance") + "/" + get(e,"text"))) return;
        // ScriptRunner already emits richer lifecycle records for these UI notices.
        if (kind.equals("console-message") && e.has("runId") && get(e, "source").equals("script")
                && !get(e, "level").equals("SCRIPT")
                && Set.of("Script started", "Script finished", "Script stopped").contains(get(e, "text"))) return;
        String runtime = get(e, "runtimeId");
        if (kind.equals("zombie-runtime") && !runtime.isEmpty())
            runtimes.putIfAbsent(runtime, "Z" + (runtimes.size() + 1));
        String label = runtime.isEmpty() ? "-" : runtimes.getOrDefault(runtime, shortId(runtime));
        if (e.has("instance")) label += "/" + get(e, "instance");
        causal.accept(e,label,summary);
        if (kind.equals("host-gone")) {
            for (String row : causal.finish()) line(row);
        }
        if (e.has("runId")) label += " #" + shortId(get(e, "runId"));
        if (e.has("watchId")) label += " @" + shortId(get(e, "watchId"));
        if (e.has("summaryId")) label += " ~" + get(e,"summaryId");
        String time = CLOCK.format(Instant.parse(get(e, "time")));
        String prefix = String.format("%s  %-22s  ", time, label);
        String description = summary == null ? describe(e, kind) : "THROW " + summary;
        if (plainConsole) console(e, prefix, description);
        else line(prefix + description.stripTrailing());
    }

    @Override public synchronized void close() {
        if (out == null) return;
        try {
            drain(true);
            finishChain();
            for (String row : causal.finish()) line(row);
        } catch (IOException ex) { System.err.println(ex); }
        try { out.close(); } catch (IOException ex) { System.err.println(ex); }
        out = null;
        try { duplicates.finish(humanPath); }
        catch (IOException ex) {
            System.err.println("BigBrother could not annotate duplicates: " + ex);
            try { duplicates.appendCounts(humanPath); }
            catch (IOException fallback) { System.err.println(fallback); }
        }
    }
}

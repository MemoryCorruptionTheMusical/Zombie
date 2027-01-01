package bigbrother;

import com.google.gson.JsonObject;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import static bigbrother.Filters.field;

/** A bounded index of retained task events. JFR can arrive after script-ended. */
final class CausalTimeline {
    private static final int LIMIT = 8192;
    private final Map<String,String> scripts = new LinkedHashMap<>();
    private final Map<String,Map<String,Task>> runs = new LinkedHashMap<>();
    private int seen, skipped;

    private record Entry(Instant at, int order, String text, Task child) {}
    private static final class Task {
        final String id;
        final List<Entry> entries = new ArrayList<>();
        String parent = "";
        Instant captured;
        int captureOrder;
        String submitter = "";
        boolean complete, started;

        Task(String id) { this.id = id; }
    }

    private static String shortId(String id) {
        return id.substring(0,Math.min(8,id.length()));
    }

    private static String clip(String text) {
        return text.length() > 250 ? text.substring(0,247) + "..." : text;
    }

    private static String delay(Instant from, Instant to) {
        if (from == null || to == null || to.isBefore(from)) return "";
        double seconds = (to.getEpochSecond() - from.getEpochSecond()) + (to.getNano() - from.getNano()) / 1e9;
        return seconds < 1 ? String.format(Locale.ROOT," after %.3f ms",seconds*1000)
                : String.format(Locale.ROOT," after %.3f s",seconds);
    }

    void accept(JsonObject e, String owner, String summary) {
        if (e.has("sha256")) return;
        String run = field(e,"runId"), kind = field(e,"event");
        if (run.isEmpty()) return;
        if (kind.equals("script-started")) {
            if (scripts.size() == LIMIT) scripts.remove(scripts.keySet().iterator().next());
            scripts.put(run,clip(owner + " / " + field(e,"script")));
            return;
        }
        String id = field(e,"taskId");
        if (id.isEmpty()) return;
        if (seen++ >= LIMIT) { skipped++; return; }
        Instant at;
        try { at = Instant.parse(field(e,"observedAt")); }
        catch (DateTimeException ex) { at = null; }
        var tasks = runs.computeIfAbsent(run,ignored -> new LinkedHashMap<>());
        Task task = tasks.computeIfAbsent(id,Task::new);
        if (e.has("parentTaskId")) task.parent = field(e,"parentTaskId");
        String thread = field(e,"threadId");
        String detail;
        switch (kind) {
            case "task-captured" -> {
                task.captured = at;
                task.captureOrder = seen;
                task.submitter = thread;
                return;
            }
            case "task-started" -> {
                task.started = true;
                detail = field(e,"thread") + " #" + thread + " started"
                        + delay(task.captured,at);
            }
            case "task-returned", "task-rejected", "task-threw" -> {
                task.complete = true;
                detail = "Task " + kind.substring(5);
            }
            default -> {
                String site = e.has("class") ? field(e,"class") + "." + field(e,"method")
                        + (e.has("line") ? ":" + field(e,"line") : "") + "  " : "";
                String event = e.has("exceptionType") ? field(e,"exceptionType") + "  " + field(e,"text") : kind;
                detail = owner + "  " + (summary == null ? site + event : summary);
            }
        }
        task.entries.add(new Entry(at,seen,clip(detail),null));
    }

    List<String> finish() {
        List<String> lines = new ArrayList<>();
        if (runs.isEmpty()) return lines;
        lines.add("");
        lines.add("ASYNC TIMELINE  |  Delays measured from task capture");
        runs.forEach((run,tasks) -> {
            lines.add("");
            lines.add(scripts.getOrDefault(run,"Script unavailable") + "  #" + shortId(run));
            List<Task> roots = new ArrayList<>();
            for (var task : tasks.values()) {
                Task parent = tasks.get(task.parent);
                if (parent == null) roots.add(task);
                else parent.entries.add(new Entry(task.captured,task.captureOrder,"",task));
            }
            var visited = new HashSet<Task>();
            for (var task : roots) render(task, "  ", visited, lines::add);
            for (var task : tasks.values()) {
                if (!visited.contains(task)) render(task,"  ",visited,lines::add);
            }
        });
        if (skipped > 0) lines.add("Timeline limit reached, " + skipped + " more events in JSONL");
        lines.add("");
        runs.clear();
        return lines;
    }

    private void render(Task task, String indent, Set<Task> visited, Consumer<String> line) {
        if (!visited.add(task)) return;
        String source = task.submitter.isEmpty() ? " (capture unavailable)" : " from thread #" + task.submitter;
        if (indent.length() == 2 && !task.parent.isEmpty()) source += " (parent #" + shortId(task.parent) + ")";
        line.accept(indent + "Task #" + shortId(task.id) + source);
        String next = indent + "  ";
        task.entries.sort(Comparator.comparing(Entry::at,Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingInt(Entry::order));
        for (var entry : task.entries) {
            if (entry.child() == null) line.accept(next + entry.text());
            else if (next.length() <= 32) render(entry.child(),next,visited,line);
        }
        if (!task.complete) line.accept(next + (task.started ? "No recorded completion" : "No recorded outcome"));
    }
}

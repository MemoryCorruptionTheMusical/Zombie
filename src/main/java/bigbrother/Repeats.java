package bigbrother;

import com.google.gson.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import static bigbrother.Filters.field;

final class Repeats {
    private static final int LIMIT = 1024;
    private final Map<JsonObject, Group> groups = new LinkedHashMap<>();
    private long sequence;
    private final long window;
    private final Consumer<JsonObject> emit;

    private static final class Group {
        final long opened = System.nanoTime();
        final JsonObject first;
        String last;
        int count = 1;
        Group(JsonObject first) { this.first = first; }
    }

    Repeats(int seconds, Consumer<JsonObject> emit) {
        if (seconds < 1 || seconds > 3600) throw new IllegalArgumentException("summarySeconds must be 1..3600");
        window = Duration.ofSeconds(seconds).toNanos();
        this.emit = emit;
    }

    boolean first(JsonObject event) {
        var key = event.deepCopy();
        key.remove("time");
        key.remove("observedAt");
        key.remove("durationMs");
        if (key.has("text")) key.addProperty("text", field(key,"text").replaceFirst(
                "^\\d{4}-\\d\\d-\\d\\d[ T]\\d\\d:\\d\\d:\\d\\d[.,0-9]* (?:[A-Z]{2,5} )?(?=\\[)", ""));
        var group = groups.get(key);
        if (group != null && System.nanoTime() - group.opened < window) {
            group.count++;
            group.last = field(event,"time");
            return false;
        }
        if (group != null) finish(groups.remove(key));
        if (groups.size() >= LIMIT) finish(groups.remove(groups.keySet().iterator().next()));
        event.addProperty("summaryId", ++sequence);
        groups.put(key, new Group(event.deepCopy()));
        return true;
    }

    void flush(boolean all) {
        var it = groups.values().iterator();
        while (it.hasNext()) {
            var group = it.next();
            if (!all && System.nanoTime() - group.opened < window) break;
            it.remove();
            finish(group);
        }
    }

    private void finish(Group group) {
        if (group.count < 2) return;
        var first = group.first;
        String start = field(first, "time");
        double seconds = Duration.between(Instant.parse(start), Instant.parse(group.last)).toMillis() / 1000.0;
        var result = ExitTrace.event("repeat", "originalEvent", field(first,"event"), "count", group.count,
                "first", start, "last", group.last, "perSecond", seconds > 0 ? (group.count - 1) / seconds : null);
        for (String key : List.of("summaryId","runtimeId","instance","thread","runId","watchId","level","block","class","method","exceptionType"))
            if (first.has(key)) result.add(key, first.get(key));
        emit.accept(result);
    }
}

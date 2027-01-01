package bigbrother;

import com.google.gson.JsonObject;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;

/** Human output only. Retain the first line in chronological position, even across interleaved events. */
final class DuplicateThrows {
    private static final int LIMIT = 32768;
    private final Map<JsonObject,Group> groups = new LinkedHashMap<>();
    private final Map<Long,Group> repeated = new TreeMap<>();

    private static final class Group {
        final long line;
        Instant first, last;
        long count = 1;

        Group(long line, Instant at) {
            this.line = line;
            first = last = at;
        }

        String timing() {
            double seconds = (last.getEpochSecond() - first.getEpochSecond())
                    + (last.getNano() - first.getNano()) / 1e9;
            String rate = seconds > 0 ? String.format(Locale.ROOT," | %.2f/s",(count-1)/seconds) : "";
            return "  [first " + first + " | last " + last + rate + "]";
        }
    }

    boolean duplicate(JsonObject event, long line) {
        Instant at;
        try { at = Instant.parse(Filters.field(event,event.has("observedAt") ? "observedAt" : "time")); }
        catch (DateTimeException ex) { return false; }
        var key = event.deepCopy();
        key.remove("time");
        key.remove("observedAt");
        Group group = groups.get(key);
        if (group == null) {
            // Once full, print new identities in full. Never silently drop an event.
            if (groups.size() < LIMIT) groups.put(key,new Group(line,at));
            return false;
        }
        if (++group.count == 2) repeated.put(group.line,group);
        if (at.isBefore(group.first)) group.first = at;
        if (at.isAfter(group.last)) group.last = at;
        return true;
    }

    // The live file stays readable. Only replace it after a complete annotated copy exists.
    void finish(Path log) throws IOException {
        if (repeated.isEmpty()) return;
        Path temp = Files.createTempFile(log.toAbsolutePath().getParent(),"human-", ".tmp");
        try {
            try (var input = Files.newBufferedReader(log);
                 var output = Files.newBufferedWriter(temp)) {
                long number = 0;
                String row;
                while ((row = input.readLine()) != null) {
                    Group group = repeated.get(++number);
                    if (group != null) {
                        int marker = row.indexOf("  THROW ");
                        if (marker < 0) throw new IOException("Missing throw on line " + number);
                        int pos = marker + "  THROW ".length();
                        row = row.substring(0,pos) + group.count + "x " + row.substring(pos) + group.timing();
                    }
                    output.write(row);
                    output.newLine();
                }
            }
            Files.move(temp,log,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    void appendCounts(Path log) throws IOException {
        try (var writer = Files.newBufferedWriter(log,StandardOpenOption.APPEND)) {
            for (var group : repeated.values()) {
                writer.write("THROW on line " + group.line + " occurred " + group.count + " times" + group.timing());
                writer.newLine();
            }
        }
    }
}

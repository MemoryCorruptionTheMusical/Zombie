package bigbrother;

import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Decides what reaches JSONL. All producers retain their original in-memory record. */
final class Retention {
    private static final Set<String> IDENTITY = Set.of("event", "time", "runtimeId", "runId", "watchId");
    private final Map<String, String> rules;
    private final Filters filters;
    private final boolean keepSuccessfulCompletions;

    Retention(Policy policy, boolean keepSuccessfulCompletions) {
        filters = new Filters(policy);
        rules = Map.copyOf(policy.retention);
        this.keepSuccessfulCompletions = keepSuccessfulCompletions;
        for (var entry : rules.entrySet()) {
            Filters.check(entry.getValue());
            if (entry.getKey().isBlank())
                throw new IllegalArgumentException("Invalid retention rule for " + entry.getKey());
        }
    }

    String action(JsonObject record) {
        String match = filters.match(record);
        if (match != null) return match;
        String type = Filters.field(record, "event");
        if (rules.containsKey(type)) return rules.get(type);
        if (!keepSuccessfulCompletions && type.equals("script-ended")
                && Filters.field(record,"outcome").equals("returned")) return "discard";
        return "keep";
    }

    static JsonObject hash(JsonObject record) {
        MessageDigest sha256;
        try { sha256 = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
        var result = new JsonObject();
        var hashes = new JsonObject();
        for (var entry : record.entrySet()) {
            if (IDENTITY.contains(entry.getKey())) {
                result.add(entry.getKey(), entry.getValue());
            } else {
                byte[] bytes = ordered(entry.getValue()).toString().getBytes(StandardCharsets.UTF_8);
                hashes.addProperty(entry.getKey(), HexFormat.of().formatHex(sha256.digest(bytes)));
            }
        }
        result.add("sha256", hashes);
        return result;
    }

    private static JsonElement ordered(JsonElement value) {
        if (value.isJsonObject()) {
            var sorted = new JsonObject();
            new TreeMap<>(value.getAsJsonObject().asMap()).forEach((k,v) -> sorted.add(k, ordered(v)));
            return sorted;
        }
        if (value.isJsonArray()) {
            var array = new JsonArray();
            value.getAsJsonArray().forEach(item -> array.add(ordered(item)));
            return array;
        }
        return value;
    }
}

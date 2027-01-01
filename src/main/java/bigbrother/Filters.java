package bigbrother;

import com.google.gson.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** Ordered rules. Fields within a rule must all match. */
final class Filters {
    private record Rule(List<Predicate<JsonObject>> tests, String action) {}
    private final List<Rule> rules = new ArrayList<>();
    private static final Set<String> ACTIONS = Set.of("keep", "discard", "hash", "summarize");

    static void check(String action) {
        if (action == null || !ACTIONS.contains(action)) throw new IllegalArgumentException("Unknown action: " + action);
    }

    Filters(Policy policy) {
        this(policy.filters, ACTIONS);
    }

    Filters(List<Map<String,String>> specs, Set<String> allowed) {
        for (var spec : specs) {
            String action = spec.get("action");
            if (action == null || !allowed.contains(action)) throw new IllegalArgumentException("Unsupported action: " + action);
            List<Predicate<JsonObject>> tests = new ArrayList<>();
            spec.forEach((key, value) -> {
                switch (key) {
                    case "action" -> {}
                    case "regex" -> {
                        Pattern pattern = Pattern.compile(value);
                        tests.add(e -> e.has("text") && pattern.matcher(field(e, "text")).find());
                    }
                    case "contains" -> tests.add(e -> field(e, "text").contains(value));
                    case "package" -> tests.add(e -> field(e, "class").startsWith(value + "."));
                    case "attribution", "loaderId", "threadId", "scriptInstance", "event", "runtimeId", "instance", "level", "thread", "class", "method",
                         "block", "source", "runId", "exceptionType", "disposition", "outcome", "script", "loggedThread" ->
                        tests.add(e -> value.equals(field(e, key)));
                    default -> throw new IllegalArgumentException("Unknown filter key: " + key);
                }
            });
            rules.add(new Rule(tests, action));
        }
    }

    static String field(JsonObject e, String key) {
        JsonElement value = e.get(key);
        if (value == null && key.equals("class")) value = e.get("writerClass");
        if (value == null && key.equals("method")) value = e.get("writerMethod");
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    String match(JsonObject record) {
        for (Rule rule : rules) {
            if (rule.tests.stream().allMatch(test -> test.test(record))) return rule.action;
        }
        return null;
    }
}

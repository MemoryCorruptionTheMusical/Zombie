package bigbrother;

import com.google.gson.JsonObject;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import static bigbrother.Filters.field;

/** Only receives records after the retention decision. */
final class SessionReport {
    static final Pattern EXCEPTION = Pattern.compile(
            "^(?:Exception in thread \"[^\"]+\" )?([\\w.$]+(?:Exception|Error))(?::|$)");
    private static final Pattern FRAME = Pattern.compile("^at (?:[^\\s(]*/)?([\\w.$]+\\([^)]*\\))");
    private final Map<String,String> running = new LinkedHashMap<>();
    private final Map<String,String> lastMessage = new HashMap<>();
    private final Map<String,String> runtimes = new LinkedHashMap<>();
    private final List<String> exits = new ArrayList<>();
    private final Set<String> live = new LinkedHashSet<>();
    private final Set<String> processes = new HashSet<>();
    private final Map<String,String> pending = new HashMap<>();
    private final Map<String,Integer> failures = new LinkedHashMap<>();
    private final Set<String> uncaught = new HashSet<>();
    private final List<String> notes = new ArrayList<>();
    private final Path path;
    private String started, ended;
    private final Map<String,Map<String,Integer>> correlated = new LinkedHashMap<>();
    private int thrown;
    private final Map<String,Integer> activity = new TreeMap<>();
    private int instances, scripts, failed, warnings, errors, exceptions, dropped, hashed;
    private String outstanding = "unknown";

    SessionReport(Path json) {
        path = json.resolveSibling(json.getFileName().toString().replaceFirst("[.]jsonl$", "") + ".report.txt");
    }

    private void note(String text) {
        if (notes.size() < 30) notes.add(text.replace('\r',' ').replace('\n',' '));
    }

    private void failure(String description) {
        exceptions++;
        if (failures.size() >= 1000 && !failures.containsKey(description)) description = "Other exceptions (group limit)";
        failures.merge(description, 1, Integer::sum);
    }

    private void console(JsonObject e, String owner) {
        String level = field(e,"level");
        if (level.equals("WARN")) warnings++;
        if (level.equals("ERROR")) errors++;
        String key = owner + "/" + field(e,"threadId") + "/" + field(e,"runId") + "/" + field(e,"source");
        for (String line : field(e,"text").split("\\R")) {
            String text = line.strip();
            var frame = FRAME.matcher(text);
            if (frame.find()) {
                if (pending.containsKey(key) && !frame.group(1).matches("^(java|javax|jdk|sun|com\\.sun)\\..*"))
                    failure(pending.remove(key) + " at " + frame.group(1));
                continue;
            }
            if (text.startsWith("Caused by:") || text.startsWith("Suppressed:")) {
                note(owner + " " + text);
                continue;
            }
            if (pending.containsKey(key)) failure(pending.remove(key));
            var type = EXCEPTION.matcher(text);
            if (type.find()) {
                String status = uncaught.remove(key) || text.startsWith("Exception in thread ") ? "uncaught" : "logged";
                pending.put(key, owner + " " + status + " " + type.group(1));
                if (text.contains("already loaded in another classloader")) note(owner + " " + text);
            } else if (level.equals("ERROR") && text.endsWith("Uncaught exception:")) {
                uncaught.add(key);
            } else {
                uncaught.remove(key);
                if (level.equals("ERROR")) note(owner + " " + text);
            }
        }
    }

    void accept(JsonObject e) {
        if (e.has("sha256")) { hashed++; return; }
        String runtime = field(e,"runtimeId");
        String owner = (runtime.isEmpty() ? "" : runtime.substring(0, Math.min(runtime.length(),8)) + "/")
                + field(e,"instance");
        if (owner.isEmpty()) owner = "[" + field(e,"thread") + "]";
        String run = field(e,"runId");
        if (e.has("attribution") && !run.isEmpty()) {
            String key = field(e,"scriptInstance") + " #" + run + " -> " + owner;
            if (correlated.size() < 1000 || correlated.containsKey(key))
                correlated.computeIfAbsent(key, ignored -> new TreeMap<>()).merge(field(e,"event"),1,Integer::sum);
        }
        String pid = field(e,"pid") + " " + field(e,"started");
        switch (field(e,"event")) {
            case "observing" -> started = field(e,"hostStarted");
            case "zombie-runtime" -> runtimes.put(runtime, "JVM " + field(e,"pid") + " runtime " + runtime
                    + (e.has("parentRuntimeId") ? " child of " + field(e,"parentRuntimeId") : " root"));
            case "target-created" -> instances++;
            case "script-started" -> {
                scripts++;
                running.put(run, owner + " #" + run + " source SHA-256 " + field(e,"sourceSha256")
                        + " buffer " + field(e,"script"));
            }
            case "script-ended" -> {
                running.remove(run);
                lastMessage.remove(run);
                if (field(e,"outcome").equals("threw")) {
                    failed++;
                    note(owner + " failed " + field(e,"script") + ":" + field(e,"line") + " " + field(e,"exceptionType"));
                }
            }
            case "exit-request" -> {
                String source = running.remove(run);
                String last = lastMessage.remove(run);
                exits.add((source == null ? owner : source) + (e.has("line") ? ":" + field(e,"line") : "")
                        + " requested exit " + field(e,"requestedStatus"));
                if (last != null) exits.add("Last retained message for this run: " + last);
            }
            case "block-attach" -> {
                if (field(e,"status").equals("FAILED")) note(owner + " Block " + field(e,"block") + " failed " + field(e,"exceptionType"));
            }
            case "console-message" -> {
                console(e, owner);
                if (running.containsKey(run)) lastMessage.put(run, field(e,"text").replace('\n',' ').replace('\r',' '));
            }
            case "exception-thrown", "network-error", "native-error" -> {
                thrown++;
                if (field(e,"text").contains("already loaded in another classloader"))
                    note(owner + " " + field(e,"text"));
            }
            case "jvm-change", "file-change", "socket-io", "thread-start", "thread-end", "class-load",
                 "native-load","native-present","native-unload","reflection","transformation","retransform",
                 "window-open","window-close" -> activity.merge(field(e,"event"),1,Integer::sum);
            case "host-block-error","observer-block-error","file-watch-error","state-error" ->
                note(field(e,"event") + " " + field(e,"error"));
            case "process-origin", "process-seen" -> {
                processes.add(pid);
                if (field(e,"event").equals("process-seen")) live.add(pid);
            }
            case "process-gone" -> live.remove(pid);
            case "observations-dropped" -> dropped += e.get("count").getAsInt();
            case "host-gone" -> {
                ended = field(e,"time");
                outstanding = live.isEmpty() ? "none" : String.join(", ",live);
            }
        }
    }

    void write() {
        try (var out = new PrintWriter(Files.newBufferedWriter(path))) {
            out.println("BIG BROTHER  /  SESSION REPORT");
            out.println("Counts reflect retained events. Repeats included.");
            if (started != null && ended != null) {
                long secs = Duration.between(Instant.parse(started),Instant.parse(ended)).toSeconds();
                out.printf("Host lifetime     %02d:%02d:%02d%n", secs/3600, secs/60%60, secs%60);
            }
            out.printf("Instances         %d%nScripts           %d started, %d failed%n", instances, scripts, failed);
            out.printf("Processes seen    %d%nWarnings          %d%nErrors            %d%n", processes.size(),warnings,errors);
            var groups = new LinkedHashMap<>(failures);
            pending.values().forEach(name -> groups.merge(name,1,Integer::sum));
            out.printf("Logged exceptions %d in %d groups%n", exceptions + pending.size(), groups.size());
            if (thrown > 0) out.printf("JFR throws        %d (may overlap logged exceptions)%n", thrown);
            activity.forEach((key,value) -> out.printf("%-18s%d%n",key,value));
            out.printf("Reported drops    %d%nHashed records    %d%n", dropped, hashed);
            runtimes.values().forEach(out::println);
            exits.forEach(out::println);
            if (!correlated.isEmpty()) out.println("Flight Recorder events by script run and attributed instance");
            correlated.forEach((key,counts) -> out.println("  " + key + "  " + counts));
            out.println("Processes still observed at host exit: " + outstanding);
            running.values().forEach(name -> out.println("No recorded completion: " + name));
            out.println();
            groups.entrySet().stream().sorted(Map.Entry.<String,Integer>comparingByValue().reversed())
                    .limit(30).forEach(entry -> out.println(entry.getValue() + "x  " + entry.getKey()));
            out.println();
            notes.forEach(out::println);
            if (out.checkError()) throw new IOException("Report write failed");
        } catch (IOException ex) { System.err.println("BigBrother report: " + ex); }
    }
}

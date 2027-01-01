package bigbrother;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class Policy {
    public String delivery = "balanced";
    public int queueCapacity = 512;
    public boolean restartObserver = false;
    public boolean humanLog = true;
    public boolean enabled = true;
    public String directory = "bigbrother-logs";
    public boolean keepSuccessfulCompletions = true;
    public boolean sessionReport = true;
    public int summarySeconds = 5;
    public List<Map<String,String>> filters = List.of();
    public List<Map<String,String>> humanExceptionFilters = List.of(
            Map.of("exceptionType","java.lang.ClassNotFoundException","action","summarize"),
            Map.of("exceptionType","java.lang.NoSuchMethodException","contains",".coalesceEvents(","action","summarize"),
            Map.of("exceptionType","java.lang.NoSuchMethodError","regex","\\bjava\\.lang\\.invoke\\.\\w+\\$Holder\\.","action","summarize"),
            Map.of("action","deduplicate"));
    public Set<String> behavior = Set.of("process");
    public List<String> watchDirectories = List.of();
    public List<String> watchProperties = List.of();
    public String[] observerBlocks = {};
    public Map<String, String> retention = Map.of();

    public static Policy load() throws IOException {
        Path path = Path.of("bigbrother.json");
        if (!Files.exists(path)) return new Policy();
        try (var reader = Files.newBufferedReader(path)) {
            Policy policy = new Gson().fromJson(reader, Policy.class);
            if (policy == null || policy.directory == null || policy.observerBlocks == null || policy.retention == null
                    || policy.filters == null || policy.behavior == null || policy.watchDirectories == null
                    || policy.watchProperties == null)
                throw new IOException("Invalid bigbrother.json");
            if (policy.delivery == null || !Set.of("balanced", "strict", "passive").contains(policy.delivery))
                throw new IOException("delivery must be balanced, strict or passive");
            if (policy.queueCapacity < 1 || policy.queueCapacity > 1048576)
                throw new IOException("queueCapacity outside 1..1048576");
            return policy;
        }
    }
}

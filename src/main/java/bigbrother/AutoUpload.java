package bigbrother;

import com.google.gson.*;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Starts the packaged, headless submission helper for completed sessions when a
 * console-issued personal delivery.json explicitly opts into automatic upload.
 * This class never reads credential values into logs and never blocks gameplay:
 * it runs in the observer after the host is gone, or a short-lived background
 * process while the game is starting. The actual uploader is submit.jar --auto.
 */
public final class AutoUpload {
    private AutoUpload() {}

    private static List<Path> installDirectories() throws Exception {
        var out = new ArrayList<Path>();
        try {
            URI location = AutoUpload.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            Path path = Path.of(location).toAbsolutePath();
            if (Files.isRegularFile(path)) path = path.getParent();
            out.add(path);
            if (path.getParent() != null) out.add(path.getParent());
        } catch (Exception ignored) {}
        return out;
    }

    static Path configPath() {
        String override = System.getenv("ZOMBIE_BB_DELIVERY_CONFIG");
        if (override != null && !override.isBlank()) {
            Path explicit = Path.of(override).toAbsolutePath().normalize();
            return Files.isRegularFile(explicit) ? explicit : null;
        }
        try {
            var candidates = new ArrayList<Path>();
            candidates.add(Path.of("delivery.json").toAbsolutePath());
            for (Path directory : installDirectories()) candidates.add(directory.resolve("delivery.json"));
            for (Path candidate : candidates) {
                if (!Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS) || Files.size(candidate) > 8192) continue;
                return candidate.toAbsolutePath().normalize();
            }
        } catch (Exception ignored) {}
        return null;
    }

    /** Only a personal configuration with an explicit boolean opt-in is automatic. */
    static boolean enabled(Path config) {
        if (config == null || !Files.isRegularFile(config)) return false;
        try {
            if (Files.size(config) > 8192) return false;
            JsonObject object = JsonParser.parseString(Files.readString(config, StandardCharsets.UTF_8)).getAsJsonObject();
            if (!object.has("uploadToken") || !object.has("alphaKey") || object.has("sharedToken")) return false;
            JsonElement choice = object.get("autoUpload");
            return choice != null && choice.isJsonPrimitive() && choice.getAsJsonPrimitive().isBoolean() && choice.getAsBoolean();
        } catch (Exception invalid) { return false; }
    }

    static Path submitJar() {
        String override = System.getenv("ZOMBIE_BB_SUBMIT_JAR");
        if (override != null && !override.isBlank()) {
            Path explicit = Path.of(override).toAbsolutePath().normalize();
            return Files.isRegularFile(explicit) ? explicit : null;
        }
        try {
            for (Path directory : installDirectories()) {
                Path candidate = directory.resolve("submit.jar");
                if (Files.isRegularFile(candidate)) return candidate.toAbsolutePath().normalize();
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Launch a detached uploader for a newly completed session. Called by the
     * observer only after its JSONL, human log and session report are closed.
     */
    public static void afterSession(Policy policy, Path session) {
        try {
            if (!policy.enabled || !Files.isRegularFile(session)) return;
            Path config = configPath();
            if (!enabled(config)) return;
            Path jar = submitJar();
            if (jar == null) {
                System.err.println("BigBrother automatic upload is configured but submit.jar is missing");
                return;
            }
            launch(jar, session.toAbsolutePath(), config);
        } catch (Exception unavailable) {
            System.err.println("BigBrother automatic upload could not start: " + unavailable.getMessage());
        }
    }

    /** Resume work left deferred by a previous run. Invoked as the observer starts. */
    public static void retryPending(Policy policy) {
        try {
            if (!policy.enabled) return;
            Path config = configPath();
            if (!enabled(config)) return;
            Path directory = Path.of(policy.directory).toAbsolutePath().normalize();
            if (!Files.isDirectory(directory)) return;
            Path jar = submitJar();
            if (jar == null) return;
            try (var files = Files.list(directory)) {
                for (Path marker : files.filter(p -> p.getFileName().toString().matches("session-[A-Za-z0-9_-]{1,180}\\.upload\\.json")).toList()) {
                    try {
                        JsonObject state = JsonParser.parseString(Files.readString(marker, StandardCharsets.UTF_8)).getAsJsonObject();
                        String status = state.has("status") ? state.get("status").getAsString() : "";
                        if (Set.of("uploaded", "duplicate", "rejected", "disabled").contains(status)) continue;
                        String name = marker.getFileName().toString();
                        Path session = marker.resolveSibling(name.substring(0, name.length() - ".upload.json".length()) + ".jsonl");
                        if (Files.isRegularFile(session)) launch(jar, session.toAbsolutePath(), config);
                    } catch (Exception ignored) {}
                }
            }
        } catch (Exception unavailable) {
            System.err.println("BigBrother automatic upload retry scan failed: " + unavailable.getMessage());
        }
    }

    private static void launch(Path jar, Path session, Path config) throws IOException {
        String binary = System.getProperty("os.name", "").startsWith("Windows") ? "java.exe" : "java";
        Path java = Path.of(System.getProperty("java.home"), "bin", binary);
        new ProcessBuilder(java.toString(), "-Dfile.encoding=UTF-8", "-jar", jar.toString(), "--auto", session.toString(), config.toString())
                .redirectInput(ProcessBuilder.Redirect.PIPE)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
    }
}

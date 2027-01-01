import com.google.gson.*;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;

/**
 * Headless sender for one completed session and one console-issued personal config.
 * The BigBrother observer starts this after the game host is gone. The session
 * status file records progress and lets a later Zombie launch resume deferred work.
 */
final class AutoSubmit {
    private static final Gson JSON = new GsonBuilder().serializeNulls().setPrettyPrinting().create();

    private AutoSubmit() {}

    static int run(String sessionArg, String configArg) {
        Path session = Path.of(sessionArg).toAbsolutePath().normalize();
        Path config = Path.of(configArg).toAbsolutePath().normalize();
        String filename = session.getFileName().toString();
        String stem = filename.endsWith(".jsonl") ? filename.substring(0, filename.length() - 6) : filename.replaceFirst("[.]jsonl$", "");
        Path statusPath = session.resolveSibling(stem + ".upload.json");
        // Keep the lock file so all workers keep locking the same file.
        Path lockPath = session.resolveSibling(stem + ".upload.lock");
        try (FileChannel channel = FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE); FileLock ignored = channel.tryLock()) {
            if (ignored == null) return 0;
            // A worker queued before the last upload finished may only get the lock now.
            if (!Files.notExists(statusPath)) {
                try {
                    var marker = JsonParser.parseString(Files.readString(statusPath)).getAsJsonObject();
                    String state = marker.get("status").getAsString();
                    if (!java.util.Set.of("uploading", "retrying", "deferred").contains(state)) return 0;
                } catch (RuntimeException invalid) {
                    System.err.println("Cannot verify previous upload status. Review the session manually.");
                    return 1;
                }
            }
            return upload(session, config, statusPath, stem);
        } catch (OverlappingFileLockException busy) {
            return 0;
        } catch (IOException lockError) {
            System.err.println("BigBrother auto upload could not lock the session or read its status: " + lockError.getMessage());
            return 1;
        }
    }

    private static Submission.Session readCompleted(Path session, boolean log, boolean report)
            throws IOException, InterruptedException {
        try {
            return Submission.read(session, log, report);
        } catch (Submission.ObserverRunning busy) {
            // The observer starts this worker after closing the files, just before exiting.
            if (busy.observer.pid() == ProcessHandle.current().pid()) throw busy;
            try {
                busy.observer.onExit().get(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (java.util.concurrent.TimeoutException | java.util.concurrent.ExecutionException pending) {
                throw busy;
            }
            // Take a fresh snapshot and repeat all validation after the observer exits.
            return Submission.read(session, log, report);
        }
    }

    private static int upload(Path session, Path config, Path statusPath, String stem) {
        Delivery delivery;
        try { delivery = Delivery.read(config); }
        catch (IOException invalid) { write(statusPath, stem, "rejected", 1, null, null, invalid.getMessage()); return 1; }
        if (!delivery.personal() || !delivery.autoUpload) {
            write(statusPath, stem, "disabled", 0, null, null, "Automatic upload is not enabled for this configuration.");
            return 0;
        }
        int maxAttempts;
        long baseDelay;
        try {
            maxAttempts = Integer.parseInt(System.getenv().getOrDefault("ZOMBIE_BB_AUTO_ATTEMPTS", "5"));
            baseDelay = Long.parseLong(System.getenv().getOrDefault("ZOMBIE_BB_AUTO_RETRY_MS", "5000"));
            maxAttempts = Math.max(1, Math.min(20, maxAttempts));
            baseDelay = Math.max(0, Math.min(300_000, baseDelay));
        } catch (NumberFormatException invalid) { maxAttempts = 5; baseDelay = 5000; }

        String stemName = session.getFileName().toString();
        Path readable = session.resolveSibling(stemName.replaceFirst("[.]jsonl$", "") + ".log");
        Path report = session.resolveSibling(stemName.replaceFirst("[.]jsonl$", "") + ".report.txt");
        boolean hasLog = Files.isRegularFile(readable), hasReport = Files.isRegularFile(report);
        try (Submission.Session prepared = readCompleted(session, hasLog, hasReport)) {
            for (int attempt = 1; attempt <= maxAttempts; attempt++) {
                write(statusPath, stem, "uploading", attempt, null, null, null);
                try {
                    Submission.Receipt receipt = Submission.send(delivery.endpoint, delivery.token, delivery.alphaKey, delivery.build, prepared, true);
                    String state = receipt.duplicate() ? "duplicate" : "uploaded";
                    write(statusPath, stem, state, attempt, receipt.number(), receipt.duplicate(), null);
                    System.out.println("BigBrother auto upload " + state + ": " + stemName + " receipt " + receipt.number());
                    return 0;
                } catch (Submission.HttpStatusException rejected) {
                    boolean retryable = rejected.status == 408 || rejected.status == 425 || rejected.status >= 500;
                    if (!retryable || rejected.status == 429 || attempt == maxAttempts) {
                        String state = retryable || rejected.status == 429 ? "deferred" : "rejected";
                        String reason = rejected.status == 429
                                ? "Daily quota reached. A later Zombie launch will try again after the quota resets."
                                : rejected.getMessage();
                        write(statusPath, stem, state, attempt, null, null, reason);
                        return 1;
                    }
                    long delay = Math.min(300_000, baseDelay * (1L << Math.min(10, attempt - 1)));
                    if (rejected.retryAfterSeconds > 0) delay = Math.max(delay, Math.min(300_000, rejected.retryAfterSeconds * 1000));
                    write(statusPath, stem, "retrying", attempt, null, null, rejected.getMessage());
                    Thread.sleep(delay);
                } catch (IOException transientFailure) {
                    if (attempt == maxAttempts) {
                        write(statusPath, stem, "deferred", attempt, null, null, "Console unreachable after " + attempt + " attempts: " + transientFailure.getMessage());
                        return 1;
                    }
                    write(statusPath, stem, "retrying", attempt, null, null, transientFailure.getMessage());
                    Thread.sleep(Math.min(300_000, baseDelay * (1L << Math.min(10, attempt - 1))));
                }
            }
        } catch (Submission.ObserverRunning busy) {
            write(statusPath, stem, "deferred", 0, null, null, "Observer still active or exit unconfirmed. Retry on next launch.");
            return 1;
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            write(statusPath, stem, "deferred", 0, null, null, "Auto upload interrupted; a later Zombie launch will retry.");
            return 1;
        } catch (IOException localFailure) {
            write(statusPath, stem, "rejected", 0, null, null, localFailure.getMessage());
            return 1;
        }
        write(statusPath, stem, "deferred", maxAttempts, null, null, "Auto upload did not finish.");
        return 1;
    }

    private static void write(Path path, String stem, String status, int attempt, Long receipt, Boolean duplicate, String error) {
        JsonObject state = new JsonObject();
        state.addProperty("session", stem + ".jsonl");
        state.addProperty("automatic", true);
        state.addProperty("status", status);
        state.addProperty("attempt", attempt);
        state.addProperty("updated", Instant.now().toString());
        if (receipt == null) state.add("receipt", JsonNull.INSTANCE); else state.addProperty("receipt", receipt);
        if (duplicate == null) state.add("duplicate", JsonNull.INSTANCE); else state.addProperty("duplicate", duplicate);
        if (error == null) state.add("error", JsonNull.INSTANCE); else state.addProperty("error", error.length() > 500 ? error.substring(0, 500) : error);
        try {
            Path temp = path.resolveSibling(path.getFileName() + ".tmp");
            Files.writeString(temp, JSON.toJson(state) + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            try { Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException writeFailure) {
            System.err.println("BigBrother auto upload could not write its status file: " + writeFailure.getMessage());
        }
    }
}

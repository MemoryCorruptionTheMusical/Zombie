import com.google.gson.*;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

final class Submission {
    // RC5.3 protocol ceiling only. Actual credential and daily limits live on the server.
    static final long LIMIT = 512L * 1024 * 1024;
    record Session(String filename, Path parts, long events, long text, long report) implements AutoCloseable {
        long size() { return events + Math.max(0, text) + Math.max(0, report); }
        @Override public void close() throws IOException { Files.deleteIfExists(parts); }
    }
    record Receipt(long number, boolean duplicate) {}
    static final class HttpStatusException extends IOException {
        final int status;
        final long retryAfterSeconds;
        HttpStatusException(int status, String message, long retryAfterSeconds) {
            super(message);
            this.status = status;
            this.retryAfterSeconds = retryAfterSeconds;
        }
    }

    static URI endpoint(String input) {
        URI uri = URI.create(input.strip());
        String host = uri.getHost();
        boolean local = "127.0.0.1".equals(host) || "[::1]".equals(host) || "localhost".equalsIgnoreCase(host);
        if (host == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !"/api/submit".equals(uri.getRawPath()) || !("https".equalsIgnoreCase(uri.getScheme())
                    || local && "http".equalsIgnoreCase(uri.getScheme())))
            throw new IllegalArgumentException("Use https://your-console/api/submit (HTTP only on localhost).");
        return uri;
    }

    static void validate(String key, String token, String build) {
        if (!key.isEmpty() && !key.matches("[A-Za-z0-9_-]{16,128}"))
            throw new IllegalArgumentException("Alpha keys must be 16 to 128 URL-safe characters.");
        if (!token.matches("bb_up_[A-Za-z0-9_-]{43}"))
            throw new IllegalArgumentException("A BigBrother upload credential is required to submit.");
        if (build.length() > 128 || build.chars().anyMatch(c -> c < 32))
            throw new IllegalArgumentException("Invalid build label.");
    }

    static Session read(Path file, boolean log, boolean summary) throws IOException {
        String name = file.getFileName().toString();
        if (!name.matches("session-[A-Za-z0-9_-]{1,180}\\.jsonl"))
            throw new IOException("Select a native session-*.jsonl file.");
        String stem = name.substring(0, name.length()-6);
        String[] fields = {"json_b64", "text_b64", "summary_b64"};
        long[] sizes = {-1, -1, -1};
        long left = LIMIT;
        // Freeze the exact bytes reviewed. Only encoded artifacts go to disk, never credentials.
        Path parts = Files.createTempFile("zombie-review-", ".tmp");
        try {
            try (var out = new BufferedOutputStream(Files.newOutputStream(parts))) {
                for (int i=0; i<3; i++) {
                    if (i == 1 && !log || i == 2 && !summary) continue;
                    Path path = i == 0 ? file : file.resolveSibling(stem + (i == 1 ? ".log" : ".report.txt"));
                    if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                        if (i != 0 && Files.notExists(path)) continue;
                        throw new IOException("Expected a regular session file.");
                    }
                    sizes[i] = Files.size(path);
                    left -= sizes[i];
                    if (left < 0) throw new IOException("Selected files exceed the 512 MiB RC5.3 maximum.");
                    out.write((",\"" + fields[i] + "\":\"").getBytes(StandardCharsets.US_ASCII));
                    try (var encoder = Base64.getEncoder().wrap(new FilterOutputStream(out) {
                             @Override public void write(byte[] bytes, int off, int len) throws IOException {
                                 out.write(bytes, off, len);
                             }
                             @Override public void close() {} // The next artifact shares the output.
                         });
                         var input = new SnapshotInput(path, sizes[i], encoder)) {
                        if (i == 0) verifySession(input);
                        else input.transferTo(OutputStream.nullOutputStream());
                        if (input.left != 0) throw new IOException("Session changed while preparing the upload.");
                    }
                    out.write('"');
                }
                out.write('}');
            }
            return new Session(name, parts, sizes[0], sizes[1], sizes[2]);
        } catch (Throwable ex) {
            Files.deleteIfExists(parts);
            throw ex;
        }
    }

    private static final class SnapshotInput extends InputStream {
        private final InputStream source;
        private final OutputStream target;
        private long left;
        SnapshotInput(Path path, long length, OutputStream target) throws IOException {
            source = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
            this.target = target;
            left = length;
        }
        @Override public int read(byte[] buf, int off, int len) throws IOException {
            int n = source.read(buf, off, len);
            if (n > 0) {
                if ((left -= n) < 0) throw new IOException("Session grew while preparing the upload.");
                target.write(buf, off, n);
            }
            return n;
        }
        @Override public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one,0,1) < 0 ? -1 : one[0] & 255;
        }
        @Override public void close() throws IOException { source.close(); }
    }

    static final class ObserverRunning extends IOException {
        final ProcessHandle observer;

        ObserverRunning(ProcessHandle observer) {
            super("Select a completed session after the observer exits.");
            this.observer = observer;
        }
    }

    private static void verifySession(InputStream input) throws IOException {
        long observer = -1, host = -1;
        boolean gone = false;
        int count = 0;
        var reader = new com.google.gson.stream.JsonReader(new InputStreamReader(input, StandardCharsets.UTF_8));
        // Multiple top-level JSON objects. Skip large event payloads without building a tree.
        reader.setStrictness(Strictness.LENIENT);
        try {
            while (reader.peek() != com.google.gson.stream.JsonToken.END_DOCUMENT) {
                if (++count > 100_000) throw new IOException("RC5.3 accepts at most 100,000 events.");
                String event = "";
                long hostId = -1, observerId = -1;
                reader.beginObject();
                while (reader.hasNext()) {
                    switch (reader.nextName()) {
                        case "event" -> event = reader.nextString();
                        case "hostPid" -> hostId = reader.nextLong();
                        case "observerPid" -> observerId = reader.nextLong();
                        default -> reader.skipValue();
                    }
                }
                reader.endObject();
                if (event.isBlank()) throw new IOException("Session record has no event name.");
                if ("observing".equals(event)) {
                    host = hostId;
                    observer = observerId;
                    gone = false;
                } else if ("host-gone".equals(event)) gone = host > 0 && hostId == host;
            }
        } catch (RuntimeException invalid) { throw new IOException("Invalid or incomplete session JSONL."); }
        if (!gone || observer <= 0)
            throw new IOException("Select a completed session after the observer exits.");
        var live = ProcessHandle.of(observer).filter(ProcessHandle::isAlive);
        if (live.isPresent()) throw new ObserverRunning(live.get());
    }

    // Read only for a user-approved fallback. No serial in command arguments, logs or files.
    static String board() {
        String root = System.getenv("SystemRoot");
        if (root == null) return "";
        Process child = null;
        try {
            child = new ProcessBuilder(Path.of(root, "System32/WindowsPowerShell/v1.0/powershell.exe").toString(),
                    "-NoProfile", "-NonInteractive", "-Command",
                    "(Get-CimInstance Win32_BaseBoard -ErrorAction Stop | Select-Object -First 1).SerialNumber")
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (child.waitFor(5, TimeUnit.SECONDS) && child.exitValue() == 0)
                return new String(child.getInputStream().readNBytes(512), StandardCharsets.US_ASCII).strip();
        } catch (IOException ignored) {
        } catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        finally { if (child != null && child.isAlive()) child.destroyForcibly(); }
        return "";
    }

    static String alias(URI uri, String serial, byte[] seed) throws GeneralSecurityException {
        String board = serial.strip().toUpperCase(Locale.ROOT);
        String compact = board.replaceAll("[^A-Z0-9]", "");
        boolean usable = compact.length() >= 4 && !compact.matches("0+|F+|UNKNOWN|NONE|DEFAULTSTRING|NOTSPECIFIED|SYSTEMSERIALNUMBER|TOBEFILLEDBYOEM|NOTAPPLICABLE|INVALID|123456789");
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(seed, "HmacSHA256"));
        String material = uri.getAuthority().toLowerCase(Locale.ROOT) + "\n" + (usable ? board : "");
        return (usable ? "board_" : "local_") + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(material.getBytes(StandardCharsets.UTF_8)));
    }

    static byte[] seed() throws IOException {
        Path dir = Files.createDirectories(Path.of(System.getProperty("user.home"), ".zombie"));
        Path file = dir.resolve("submission.seed");
        if (Files.notExists(file)) {
            byte[] bytes = new byte[32];
            new SecureRandom().nextBytes(bytes);
            try { Files.write(file, bytes, StandardOpenOption.CREATE_NEW); }
            catch (FileAlreadyExistsException race) { /* Another window created it. */ }
        }
        try (var input = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes = input.readNBytes(33);
            if (bytes.length != 32) throw new IOException("Invalid local submission seed.");
            return bytes;
        }
    }

    static HttpRequest.BodyPublisher payload(String key, String build, Session session) throws IOException {
        var body = new JsonObject();
        body.addProperty("filename", session.filename());
        body.addProperty("alphaKey", key);
        body.addProperty("build", build);
        String header = body.toString();
        return HttpRequest.BodyPublishers.concat(
                HttpRequest.BodyPublishers.ofString(header.substring(0,header.length()-1)),
                HttpRequest.BodyPublishers.ofFile(session.parts()));
    }

    static Receipt send(URI uri, String token, String key, String build, Session session, boolean approved)
            throws IOException, InterruptedException {
        if (!approved) throw new IllegalStateException("Submission cancelled.");
        endpoint(uri.toString());
        validate(key, token, build);
        if (key.isBlank()) throw new IllegalArgumentException("Missing report identity.");
        var request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(15))
                .header("Authorization","Bearer " + token).header("Content-Type","application/json")
                .POST(payload(key, build, session)).build();
        try (var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            var response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var input = response.body()) {
                int status = response.statusCode();
                long retryAfter = 0;
                try { retryAfter = Math.max(0, Long.parseLong(response.headers().firstValue("Retry-After").orElse("0").strip())); } catch (NumberFormatException ignored) {}
                if (status == 413) throw new HttpStatusException(status, "Submission too large for this credential or server. Omit optional files or ask the admin to check limits.", retryAfter);
                if (status == 429) throw new HttpStatusException(status, "Daily submission or bandwidth quota reached. Check with the admin or retry after UTC midnight.", retryAfter);
                if (status != 201 && status != 200) throw new HttpStatusException(status, "Console returned HTTP " + status
                        + (status >= 500 ? ". Retry later." : ". Check the endpoint, key and token."), retryAfter);
                try {
                    var reply = JsonParser.parseString(new String(input.readNBytes(4096), StandardCharsets.UTF_8)).getAsJsonObject();
                    return new Receipt(reply.get("receipt").getAsLong(), reply.get("duplicate").getAsBoolean());
                } catch (RuntimeException invalid) { throw new IOException("Unexpected submission receipt."); }
            }
        }
    }
}

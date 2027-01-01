import com.google.gson.*;
import java.io.IOException;
import java.net.URI;
import java.nio.file.*;
import java.util.Set;

/**
 * Submitter delivery settings. distribution files use sharedToken;
 * a tester's private console-generated delivery.json uses uploadToken + alphaKey.
 */
final class Delivery {
    final URI endpoint;
    final String token;
    final String alphaKey;
    final String build;
    final String label;
    final boolean autoUpload;

    private Delivery(JsonObject object) {
        if (!Set.of("endpoint", "sharedToken", "uploadToken", "alphaKey", "build", "label", "autoUpload").containsAll(object.keySet()))
            throw new IllegalArgumentException();
        endpoint = Submission.endpoint(string(object, "endpoint"));
        build = object.has("build") ? string(object, "build") : "";
        boolean personal = object.has("uploadToken") || object.has("alphaKey") || object.has("autoUpload");
        if (personal) {
            if (object.has("sharedToken")) throw new IllegalArgumentException();
            token = string(object, "uploadToken");
            alphaKey = string(object, "alphaKey");
            label = object.has("label") ? string(object, "label") : "";
            if (object.has("autoUpload") && (!object.get("autoUpload").isJsonPrimitive() || !object.getAsJsonPrimitive("autoUpload").isBoolean()))
                throw new IllegalArgumentException();
            autoUpload = object.has("autoUpload") && object.getAsJsonPrimitive("autoUpload").getAsBoolean();
            if (label.length() > 100 || label.chars().anyMatch(c -> c < 32)) throw new IllegalArgumentException();
            Submission.validate(alphaKey, token, build);
        } else {
            if (object.has("label")) throw new IllegalArgumentException();
            token = string(object, "sharedToken");
            alphaKey = null;
            label = "";
            autoUpload = false;
            Submission.validate("", token, build);
        }
    }

    boolean personal() { return alphaKey != null; }

    private static String string(JsonObject object, String name) {
        var field = object.getAsJsonPrimitive(name);
        if (field == null || !field.isString()) throw new IllegalArgumentException();
        return field.getAsString().strip();
    }

    static Delivery read(Path path) throws IOException {
        try {
            if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) || Files.size(path) > 8192)
                throw new IllegalArgumentException();
            return new Delivery(JsonParser.parseString(Files.readString(path)).getAsJsonObject());
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid delivery.json. Use the shared release settings or the private tester configuration issued by your console.");
        }
    }

    // Build-time validation and canonicalization for distributable shared settings.
    // Never package a tester's private delivery.json as a shared release file.
    public static void main(String[] args) throws IOException {
        var settings = read(Path.of(args[0]));
        if (settings.personal()) throw new IOException("Private tester delivery settings cannot be packaged as shared release settings.");
        var json = new JsonObject();
        json.addProperty("endpoint", settings.endpoint.toString());
        json.addProperty("sharedToken", settings.token);
        json.addProperty("build", settings.build);
        Files.writeString(Path.of(args[1]), json.toString(), StandardOpenOption.CREATE_NEW);
    }
}

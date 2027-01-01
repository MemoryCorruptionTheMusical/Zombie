package config;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.zip.ZipFile;

public record LaunchProfile(int java, List<ModulePatch> modulePatches, List<String> args) {
    public LaunchProfile(int java, List<ModulePatch> modulePatches) {
        this(java, modulePatches, List.of());
    }

    public LaunchProfile {
        args = args == null ? List.of() : List.copyOf(args);
    }

    public static final String ACTIVE = "zombie.launch.active";
    public static final String TARGET = "zombie.launch.target";
    public static final String PROFILE = "zombie.launch.profile";

    public record ModulePatch(String module, int donorJava, List<String> classes,
                              List<String> exports) {}

    public static Path sidecar(Path target) {
        String name = target.getFileName().toString().replaceFirst("(?i)\\.jar$", "");
        return target.resolveSibling(name + ".launch.json");
    }

    public static LaunchProfile load(Path path) throws IOException {
        var source = com.google.gson.JsonParser.parseString(Files.readString(path));
        if (!source.isJsonObject()) throw new IOException("Expected a launch profile object.");
        var json = source.getAsJsonObject();
        if (json.has("args")) {
            var values = json.get("args");
            if (!values.isJsonArray()) throw new IOException("args must be an array of strings.");
            for (var value : values.getAsJsonArray()) {
                if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString())
                    throw new IOException("Every entry in args must be a string.");
            }
            if (!json.has("java") && !json.has("modulePatches")) {
                json.addProperty("java", Runtime.version().feature());
                json.add("modulePatches", new com.google.gson.JsonArray());
            }
        }
        LaunchProfile profile = new Gson().fromJson(json, LaunchProfile.class);
        if (profile == null || profile.java < 21 || profile.modulePatches == null) {
            throw new IOException("Specify a Java version of at least 21 and a modulePatches list.");
        }
        var modules = new HashSet<String>();
        for (ModulePatch patch : profile.modulePatches) {
            if (patch == null || !binaryName(patch.module) || !modules.add(patch.module)
                    || patch.donorJava < 9 || patch.classes == null || patch.classes.isEmpty()) {
                throw new IOException("Each module patch needs a unique module, donor Java version and classes.");
            }
            for (String name : patch.classes) {
                if (!binaryName(name)) throw new IOException("Invalid class name: " + name);
            }
            if (patch.exports != null) {
                for (String export : patch.exports) {
                    if (export == null || !export.matches("[\\w.]+=[\\w.,-]+")) {
                        throw new IOException("Invalid module export: " + export);
                    }
                }
            }
        }
        return profile;
    }

    private static boolean binaryName(String name) {
        return name != null && name.matches("[\\w$]+(\\.[\\w$]+)*");
    }

    public static String identity(Path target, Path profile) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update(target.toRealPath().toString().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            return HexFormat.of().formatHex(digest.digest(Files.readAllBytes(profile)));
        } catch (NoSuchAlgorithmException ex) {
            throw new AssertionError(ex);
        }
    }

    public static int javaVersion(Path home) throws IOException {
        Properties release = new Properties();
        try (var reader = Files.newBufferedReader(home.resolve("release"))) {
            release.load(reader);
        }
        String version = release.getProperty("JAVA_VERSION", "").replace("\"", "");
        try {
            return Integer.parseInt(version.split("[.+-]", 2)[0]);
        } catch (NumberFormatException ex) {
            throw new IOException("Cannot read the Java version from " + home, ex);
        }
    }

    public List<String> stage(Path output, Map<Integer, Path> donors) throws IOException {
        var options = new ArrayList<String>();
        for (ModulePatch patch : modulePatches) {
            Path home = donors.get(patch.donorJava);
            if (home == null || javaVersion(home) != patch.donorJava) {
                throw new IOException("Select a JDK " + patch.donorJava + " donor.");
            }
            Path folder = output.resolve(patch.module);
            Path jmod = home.resolve("jmods").resolve(patch.module + ".jmod");
            try (var archive = new ZipFile(jmod.toFile())) {
                for (String name : patch.classes) {
                    String relative = name.replace('.', '/') + ".class";
                    var entry = archive.getEntry("classes/" + relative);
                    if (entry == null) throw new IOException(name + " is missing from " + jmod);
                    Path file = folder.resolve(relative);
                    Files.createDirectories(file.getParent());
                    try (var bytes = archive.getInputStream(entry)) {
                        Files.copy(bytes, file, StandardCopyOption.REPLACE_EXISTING);
                    }
                }
            }
            options.add("--patch-module");
            options.add(patch.module + "=" + folder);
            if (patch.exports != null) {
                for (String export : patch.exports) {
                    options.add("--add-exports");
                    options.add(patch.module + "/" + export);
                }
            }
        }
        return options;
    }

}

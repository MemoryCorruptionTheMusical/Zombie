package block.block;

import block.proteus.ProteusBlock;
import block.nirvana.NirvanaClassLoader;
import block.nirvana.NirvanaMappings;

import com.google.gson.Gson;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.io.FileReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.HashSet;
import java.util.Set;

public class BlockLoader {

    public URLClassLoader loader;

    public BlockLoader() {
    }

    public ApiBlock load(
            String jarPath,
            String entryClass)
            throws Exception {

        return load(
                new File(jarPath),
                entryClass,
                NirvanaMappings.empty()
        );
    }

    public ApiBlock load(
            File jar,
            String entryClass)
            throws Exception {

        return load(
                jar,
                entryClass,
                NirvanaMappings.empty()
        );
    }

    public ApiBlock load(
            File jar,
            String entryClass,
            NirvanaMappings nirvanaMappings)
            throws Exception {

        if (!jar.isFile()) {
            throw new IllegalArgumentException(
                    "Block JAR does not exist: "
                    + jar.getAbsolutePath()
            );
        }

        URL[] urls =
                blockClasspath(jar);

        if (nirvanaMappings == null
                || nirvanaMappings.isEmpty()) {

            loader =
                    new URLClassLoader(
                            urls,
                            ApiBlock.class
                                    .getClassLoader()
                    );

        } else {

            loader =
                    new NirvanaClassLoader(
                            urls,
                            ApiBlock.class
                                    .getClassLoader(),
                            nirvanaMappings
                    );
        }

        try {

            Class<?> entry =
                    Class.forName(
                            entryClass,
                            true,
                            loader
                    );

            if (!ApiBlock.class
                    .isAssignableFrom(entry)) {

                throw new IllegalArgumentException(
                        "Block entry class does not extend ApiBlock: "
                        + entryClass
                );
            }

            return (ApiBlock)
                    entry.getDeclaredConstructor()
                         .newInstance();

        } catch (Throwable ex) {

            try {
                loader.close();
            } catch (Exception ignored) {
            }

            loader = null;

            throw ex;
        }
    }

    public GraveBlock loadGrave(
            File jar,
            String entryClass)
            throws Exception {

        return loadGrave(
                jar,
                entryClass,
                NirvanaMappings.empty()
        );
    }

    public GraveBlock loadGrave(
            File jar,
            String entryClass,
            NirvanaMappings nirvanaMappings)
            throws Exception {

        if (!jar.isFile()) {
            throw new IllegalArgumentException(
                    "Grave JAR does not exist: "
                    + jar.getAbsolutePath()
            );
        }

        URL[] urls =
                blockClasspath(jar);

        if (nirvanaMappings == null
                || nirvanaMappings.isEmpty()) {

            loader =
                    new URLClassLoader(
                            urls,
                            GraveBlock.class
                                    .getClassLoader()
                    );

        } else {

            loader =
                    new NirvanaClassLoader(
                            urls,
                            GraveBlock.class
                                    .getClassLoader(),
                            nirvanaMappings
                    );
        }

        try {

            Class<?> entry =
                    Class.forName(
                            entryClass,
                            true,
                            loader
                    );

            if (!GraveBlock.class
                    .isAssignableFrom(entry)) {

                throw new IllegalArgumentException(
                        "Grave entry class does not extend GraveBlock: "
                        + entryClass
                );
            }

            return (GraveBlock)
                    entry.getDeclaredConstructor()
                         .newInstance();

        } catch (Throwable ex) {

            try {
                loader.close();
            } catch (Exception ignored) {
            }

            loader = null;

            throw ex;
        }
    }


    public List<BlockPackage> discoverAll(String path)
            throws Exception {

        return discoverAll(
                new File(path)
        );
    }

    public List<BlockPackage> discoverAll(File directory)
            throws Exception {

        if (!directory.isDirectory()) {
            throw new IllegalArgumentException(
                    "Block directory does not exist: "
                    + directory.getAbsolutePath()
            );
        }

        File[] directories = directory.listFiles(
                file -> file.isDirectory()
                        && new File(
                                file,
                                "block.json"
                        ).isFile()
        );

        if (directories == null) {
            throw new IllegalStateException(
                    "Could not enumerate block directory: "
                    + directory.getAbsolutePath()
            );
        }

        /*
         * Filesystem ordering is undefined.
         *
         * Sorting here gives us deterministic discovery and
         * diagnostics. It is NOT semantic Block load order.
         */
        Arrays.sort(
                directories,
                Comparator.comparing(
                        File::getName,
                        String.CASE_INSENSITIVE_ORDER
                )
        );

        List<BlockPackage> packages =
                new ArrayList<>();

        for (File blockDirectory : directories) {
            packages.add(
                    discoverDirectory(
                            blockDirectory
                    )
            );
        }

        return packages;
    }

    public BlockPackage discoverDirectory(String path)
            throws Exception {

        return discoverDirectory(
                new File(path)
        );
    }

    public BlockPackage discoverDirectory(File directory)
            throws Exception {

        if (!directory.isDirectory()) {
            throw new IllegalArgumentException(
                    "Block directory does not exist: "
                    + directory.getAbsolutePath()
            );
        }

        File canonicalDirectory =
                directory.getCanonicalFile();

        File manifestFile =
                new File(
                        canonicalDirectory,
                        "block.json"
                );

        if (!manifestFile.isFile()) {
            throw new IllegalArgumentException(
                    "Block directory has no block.json: "
                    + canonicalDirectory.getAbsolutePath()
            );
        }

        BlockManifest manifest;

        try (FileReader reader =
                new FileReader(manifestFile)) {

            manifest = new Gson().fromJson(
                    reader,
                    BlockManifest.class
            );
        }

        validateManifest(
                manifest,
                manifestFile
        );

        BlockType type =
                BlockType.fromManifest(
                        manifest.type
                );

        BlockPackage blockPackage =
                new BlockPackage(
                        canonicalDirectory,
                        manifestFile,
                        manifest,
                        type
                );

        blockPackage.addDiagnostic(
                BlockPhase.DISCOVERY,
                "Package discovered: "
                + canonicalDirectory.getAbsolutePath()
        );

        blockPackage.addDiagnostic(
                BlockPhase.DISCOVERY,
                "Manifest: "
                + manifestFile.getAbsolutePath()
        );

        String declaredType =
                manifest.type == null
                || manifest.type.isBlank()
                        ? "<default>"
                        : manifest.type;

        blockPackage.addDiagnostic(
                BlockPhase.DISCOVERY,
                "Declared type: "
                + declaredType
                + " -> "
                + type
        );

        return blockPackage;
    }

    public List<ApiBlock> loadAll(String path)
            throws Exception {

        return loadAll(
                new File(path)
        );
    }

    public List<ApiBlock> loadAll(File directory)
            throws Exception {

        List<BlockPackage> packages =
                discoverAll(directory);

        Set<String> graveNames =
                loadGraves(packages);

        return loadRuntime(
                packages,
                graveNames
        );
    }

    public Set<String> loadGraves(
            List<BlockPackage> packages) {

        List<BlockPackage> pending =
                new ArrayList<>();

        for (BlockPackage blockPackage : packages) {

            if (blockPackage.type
                    == BlockType.GRAVE) {

                pending.add(
                        blockPackage
                );
            }
        }

        Set<String> loadedNames =
                new HashSet<>();

        Set<String> deferredNames =
                new HashSet<>();

        while (!pending.isEmpty()) {

            boolean progress = false;

            List<BlockPackage> deferred =
                    new ArrayList<>();

            for (BlockPackage blockPackage :
                    pending) {

                List<String> missing =
                        missingDependencies(
                                blockPackage,
                                loadedNames
                        );

                if (!missing.isEmpty()) {

                    if (deferredNames.add(
                            blockPackage.name()
                    )) {

                        blockPackage.addDiagnostic(
                                BlockPhase.GRAVE,
                                "Deferred; waiting for: "
                                + String.join(
                                        ", ",
                                        missing
                                )
                        );
                    }

                    deferred.add(
                            blockPackage
                    );

                    continue;
                }

                if (deferredNames.contains(
                        blockPackage.name()
                )) {

                    blockPackage.addDiagnostic(
                            BlockPhase.GRAVE,
                            "Dependencies satisfied; retrying load"
                    );

                    printDiagnostics(
                            blockPackage
                    );
                }

                try {

                    loadGravePackage(
                            blockPackage
                    );

                    loadedNames.add(
                            blockPackage.name()
                    );

                    progress = true;

                } catch (Exception | Error ex) {

                    printDiagnostics(
                            blockPackage
                    );
                }
            }

            if (!progress) {

                printDependencyCycles(
                        deferred
                );

                for (BlockPackage blockPackage :
                        deferred) {

                    List<String> missing =
                            missingDependencies(
                                    blockPackage,
                                    loadedNames
                            );

                    blockPackage.addDiagnostic(
                            BlockPhase.GRAVE,
                            "Load failed: unresolved dependencies: "
                            + String.join(
                                    ", ",
                                    missing
                            )
                    );

                    printDiagnostics(
                            blockPackage
                    );
                }

                break;
            }

            pending = deferred;
        }

        return loadedNames;
    }

    public List<ApiBlock> loadRuntime(
            List<BlockPackage> packages,
            Set<String> alreadyLoadedNames) {
        return loadRuntime(packages, alreadyLoadedNames, null);
    }

    public List<ApiBlock> loadRuntime(List<BlockPackage> packages, Set<String> alreadyLoadedNames,
                                      BlockTrustStore trust) {
        List<ApiBlock> blocks =
                new ArrayList<>();

        List<BlockPackage> pending =
                new ArrayList<>();

        for (BlockPackage blockPackage :
                packages) {

            if (blockPackage.type
                    != BlockType.GRAVE) {

                pending.add(
                        blockPackage
                );
            }
        }

        Set<String> loadedNames =
                new HashSet<>(
                        alreadyLoadedNames
                );

        Set<String> deferredNames =
                new HashSet<>();

        while (!pending.isEmpty()) {

            boolean progress = false;

            List<BlockPackage> deferred =
                    new ArrayList<>();

            for (BlockPackage blockPackage :
                    pending) {

                List<String> missing =
                        missingDependencies(
                                blockPackage,
                                loadedNames
                        );

                if (!missing.isEmpty()) {

                    if (deferredNames.add(
                            blockPackage.name()
                    )) {

                        blockPackage.addDiagnostic(
                                phaseOf(blockPackage),
                                "Deferred; waiting for: "
                                + String.join(
                                        ", ",
                                        missing
                                )
                        );
                    }

                    deferred.add(
                            blockPackage
                    );

                    continue;
                }

                if (deferredNames.contains(
                        blockPackage.name()
                )) {

                    blockPackage.addDiagnostic(
                            phaseOf(blockPackage),
                            "Dependencies satisfied; retrying load"
                    );

                    printDiagnostics(
                            blockPackage
                    );
                }

                try {

                    String fingerprint = BlockFingerprint.fingerprint(blockPackage);
                    if (trust != null && !trust.trusts(blockPackage.name(), fingerprint)) {
                        blockPackage.addDiagnostic(phaseOf(blockPackage), "Package changed. Use Tools > Blocks to approve it.");
                        printDiagnostics(blockPackage);
                        continue;
                    }
                    ApiBlock block = loadPackage(blockPackage, fingerprint);

                    blocks.add(
                            block
                    );

                    loadedNames.add(
                            blockPackage.name()
                    );

                    progress = true;

                } catch (Exception | Error ex) {

                    printDiagnostics(
                            blockPackage
                    );
                }
            }

            if (!progress) {

                printDependencyCycles(
                        deferred
                );

                for (BlockPackage blockPackage :
                        deferred) {

                    List<String> missing =
                            missingDependencies(
                                    blockPackage,
                                    loadedNames
                            );

                    blockPackage.addDiagnostic(
                            phaseOf(blockPackage),
                            "Load failed: unresolved dependencies: "
                            + String.join(
                                    ", ",
                                    missing
                            )
                    );

                    printDiagnostics(
                            blockPackage
                    );
                }

                break;
            }

            pending = deferred;
        }

        return blocks;
    }

    public GraveBlock loadGravePackage(
            BlockPackage blockPackage)
            throws Exception {

        if (blockPackage.type
                != BlockType.GRAVE) {

            throw new IllegalArgumentException(
                    "Block package is not a Grave: "
                    + blockPackage.name()
            );
        }

        BlockManifest manifest =
                blockPackage.manifest;

        File blockJar =
                new File(
                        blockPackage.directory,
                        manifest.jar
                );

        blockPackage.addDiagnostic(
                BlockPhase.GRAVE,
                "Load started"
        );

        blockPackage.addDiagnostic(
                BlockPhase.GRAVE,
                "JAR: "
                + blockJar.getAbsolutePath()
        );

        blockPackage.addDiagnostic(
                BlockPhase.GRAVE,
                "Entry: "
                + manifest.entry
        );

        long started =
                System.nanoTime();

        try {
            System.out.println();
            System.out.println(
                    "[GRAVE] Awakening "
                    + blockPackage.name()
                    + "..."
            );
            GraveBlock grave =
                loadGrave(
                        blockJar,
                        manifest.entry,
                        NirvanaMappings.parse(
                                manifest.nirvana
                        )
                );

            grave.awaken();

            long elapsed =
                    System.nanoTime()
                    - started;
            System.out.printf(
                    "[GRAVE] %s awakened (%.3f ms)%n",
                    blockPackage.name(),
                    elapsed / 1_000_000.0
            );
            
            //empty line just for readability
            System.out.println();
            
            blockPackage.addDiagnostic(
                    BlockPhase.GRAVE,
                    "Awakened successfully",
                    elapsed
            );

            blockPackage.addDiagnostic(
                    BlockPhase.GRAVE,
                    "Classloader: "
                    + identity(
                            grave.getClass()
                                 .getClassLoader()
                    )
            );

            return grave;

        } catch (Throwable ex) {

            long elapsed =
                    System.nanoTime()
                    - started;

            blockPackage.addDiagnostic(
                    BlockPhase.GRAVE,
                    "Awakening failed",
                    ex,
                    elapsed
            );

            throw ex;
        }
    }

    public ApiBlock loadDirectory(String path)
            throws Exception {

        return loadDirectory(
                new File(path)
        );
    }

    public ApiBlock loadDirectory(File directory)
            throws Exception {

        return loadPackage(
                discoverDirectory(
                        directory
                )
        );
    }

    public ApiBlock loadPackage(BlockPackage source) throws Exception {
        return loadPackage(source, BlockFingerprint.fingerprint(source));
    }

    public ApiBlock loadPackage(BlockPackage source, String fingerprint) throws Exception {
        if (source.type == BlockType.GRAVE) throw new IllegalArgumentException("Graves require startup");
        Path root = source.directory.toPath().toRealPath();
        Path snapshot = Files.createTempDirectory("zombie-block-");
        try {
            try (var paths = Files.walk(root)) {
                for (Path path : paths.toList()) {
                    if (!path.toRealPath().startsWith(root) || Files.isSymbolicLink(path))
                        throw new IOException("Block package contains a linked path: " + path);
                    if (path.equals(root)) continue;
                    Path destination = snapshot.resolve(root.relativize(path));
                    if (Files.isDirectory(path)) Files.createDirectories(destination);
                    else if (Files.isRegularFile(path)) Files.copy(path, destination, StandardCopyOption.COPY_ATTRIBUTES);
                    else throw new IOException("Unsupported Block package entry: " + path);
                }
            }
            if (!fingerprint.equals(BlockFingerprint.fingerprintDirectory(snapshot.toFile())))
                throw new IOException("Block files changed during loading. Refresh and try again.");
            BlockPackage staged = discoverDirectory(snapshot.toFile());
            BlockLoader runtime = new BlockLoader();
            ApiBlock block;
            try {
                block = runtime.loadStaged(staged);
            } finally {
                staged.diagnostics().forEach(d -> source.addDiagnostic(d.phase(), d.message(), d.cause()));
            }
            block.sourcePackage = source;
            block.releasePackage = () -> {
                try {
                    if (runtime.loader != null) runtime.loader.close();
                } catch (IOException ex) {
                    ex.printStackTrace();
                } finally {
                    deleteSnapshot(snapshot);
                }
            };
            return block;
        } catch (Exception | Error ex) {
            deleteSnapshot(snapshot);
            throw ex;
        }
    }

    private static void deleteSnapshot(Path snapshot) {
        try (var paths = Files.walk(snapshot)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        } catch (IOException ex) {
            ex.printStackTrace();
        }
    }

    private ApiBlock loadStaged(BlockPackage blockPackage) throws Exception {
        BlockManifest manifest =
                blockPackage.manifest;

        ApiBlock block;

        switch (blockPackage.type) {

            case TOMBSTONE -> {

                File blockJar =
                        new File(
                                blockPackage.directory,
                                manifest.jar
                        );

                blockPackage.addDiagnostic(
                        BlockPhase.TOMBSTONE,
                        "Load started"
                );

                blockPackage.addDiagnostic(
                        BlockPhase.TOMBSTONE,
                        "JAR: "
                        + blockJar.getAbsolutePath()
                );

                blockPackage.addDiagnostic(
                        BlockPhase.TOMBSTONE,
                        "Entry: "
                        + manifest.entry
                );

                long started =
                        System.nanoTime();

                try {

                    if (!blockJar.isFile()) {
                        throw new IllegalArgumentException(
                                "Block JAR does not exist: "
                                + blockJar.getAbsolutePath()
                        );
                    }

                block =
                        load(
                                blockJar,
                                manifest.entry,
                                NirvanaMappings.parse(
                                        manifest.nirvana
                                )
                        );

                    long elapsed =
                            System.nanoTime()
                            - started;

                    blockPackage.addDiagnostic(
                            BlockPhase.TOMBSTONE,
                            "Load succeeded",
                            elapsed
                    );

                    ClassLoader classLoader =
                            block.getClass()
                                 .getClassLoader();

                    blockPackage.addDiagnostic(
                            BlockPhase.TOMBSTONE,
                            "Classloader: "
                            + identity(
                                    classLoader
                            )
                    );

                } catch (Throwable ex) {

                    long elapsed =
                            System.nanoTime()
                            - started;

                    blockPackage.addDiagnostic(
                            BlockPhase.TOMBSTONE,
                            "Load failed",
                            ex,
                            elapsed
                    );

                    throw ex;
                }
            }

            case LAZARUS -> {

                File definitionFile =
                        manifest.definition == null
                        ? null
                        : new File(
                                blockPackage.directory,
                                manifest.definition
                        );

                blockPackage.addDiagnostic(
                        BlockPhase.LAZARUS,
                        "Load started"
                );

                if (definitionFile != null) {

                    blockPackage.addDiagnostic(
                            BlockPhase.LAZARUS,
                            "Definition: "
                            + definitionFile
                                    .getAbsolutePath()
                    );
                }

                long started =
                        System.nanoTime();

                try {

                    block = new ProteusBlock(
                            manifest.name,
                            manifest.definition
                    );

                    long elapsed =
                            System.nanoTime()
                            - started;

                    blockPackage.addDiagnostic(
                            BlockPhase.LAZARUS,
                            "Load succeeded",
                            elapsed
                    );

                    blockPackage.addDiagnostic(
                            BlockPhase.LAZARUS,
                            "Implementation: "
                            + block.getClass()
                                   .getName()
                    );

                    blockPackage.addDiagnostic(
                            BlockPhase.LAZARUS,
                            "Classloader: "
                            + identity(
                                    block.getClass()
                                         .getClassLoader()
                            )
                    );

                } catch (Throwable ex) {

                    long elapsed =
                            System.nanoTime()
                            - started;

                    blockPackage.addDiagnostic(
                            BlockPhase.LAZARUS,
                            "Load failed",
                            ex,
                            elapsed
                    );

                    throw ex;
                }
            }

            case GRAVE ->
                throw new IllegalArgumentException(
                        "Graves must be loaded during the Grave pass: "
                        + manifest.name
                );

            default ->
                throw new IllegalStateException(
                        "Unhandled block type: "
                        + blockPackage.type
                );
        }

        block.directory =
                blockPackage.directory;

        /*
         * The manifest declares the shapes this Block knows
         * how to assume. It does not select one.
         */
        if (manifest.targets != null) {

            block.targets.putAll(
                    manifest.targets
            );
        }

        return block;
    }

    /*
     * Compatibility-facing string representation.
     *
     * Internally, BlockType should be used instead.
     */
    public String blockType(
            BlockManifest manifest) {

        return switch (
                BlockType.fromManifest(
                        manifest.type
                )
        ) {

            case GRAVE ->
                "grave";

            case TOMBSTONE ->
                "tombstone";

            case LAZARUS ->
                "lazarus";
        };
    }

    public void validateManifest(
            BlockManifest manifest,
            File manifestFile) {

        if (manifest == null) {

            throw new IllegalArgumentException(
                    "Empty block manifest: "
                    + manifestFile.getAbsolutePath()
            );
        }

        if (manifest.name == null
                || manifest.name.isBlank()) {

            throw new IllegalArgumentException(
                    "Block manifest has no name: "
                    + manifestFile.getAbsolutePath()
            );
        }

        BlockType type =
                BlockType.fromManifest(
                        manifest.type
                );

        switch (type) {

            case TOMBSTONE -> {

                if (manifest.entry == null
                        || manifest.entry.isBlank()) {

                    throw new IllegalArgumentException(
                            "Tombstone block manifest "
                            + "has no entry class: "
                            + manifestFile.getAbsolutePath()
                    );
                }

                if (manifest.jar == null
                        || manifest.jar.isBlank()) {

                    throw new IllegalArgumentException(
                            "Tombstone block manifest "
                            + "has no JAR: "
                            + manifestFile.getAbsolutePath()
                    );
                }
            }

            case LAZARUS -> {

                if (manifest.definition == null
                        || manifest.definition.isBlank()) {

                    throw new IllegalArgumentException(
                            "Lazarus block manifest "
                            + "has no definition: "
                            + manifestFile.getAbsolutePath()
                    );
                }
            }

            case GRAVE -> {

                if (manifest.entry == null
                        || manifest.entry.isBlank()) {

                    throw new IllegalArgumentException(
                            "Grave block manifest "
                            + "has no entry class: "
                            + manifestFile.getAbsolutePath()
                    );
                }

                if (manifest.jar == null
                        || manifest.jar.isBlank()) {

                    throw new IllegalArgumentException(
                            "Grave block manifest "
                            + "has no JAR: "
                            + manifestFile.getAbsolutePath()
                    );
                }
            }

            default ->
                throw new IllegalStateException(
                        "Unhandled block type: "
                        + type
                );
        }

        if (manifest.dependencies != null) {

            for (String dependency :
                    manifest.dependencies) {

                if (dependency == null
                        || dependency.isBlank()) {

                    throw new IllegalArgumentException(
                            "Block manifest contains "
                            + "an empty dependency: "
                            + manifestFile.getAbsolutePath()
                    );
                }
            }
        }

        if (manifest.targets != null) {

            for (var entry :
                    manifest.targets.entrySet()) {

                if (entry.getKey() == null
                        || entry.getKey().isBlank()) {

                    throw new IllegalArgumentException(
                            "Block manifest contains "
                            + "an empty target name: "
                            + manifestFile.getAbsolutePath()
                    );
                }

                if (entry.getValue() == null
                        || entry.getValue().isBlank()) {

                    throw new IllegalArgumentException(
                            "Block target '"
                            + entry.getKey()
                            + "' has no mapping file: "
                            + manifestFile.getAbsolutePath()
                    );
                }
            }
        }
    }

    public void printDiagnostics(
            BlockPackage blockPackage) {

        System.err.println();
        System.err.println(
                "[BLOCK] "
                + blockPackage.name()
        );

        for (BlockDiagnostic diagnostic :
                blockPackage.diagnostics()) {

            StringBuilder line =
                    new StringBuilder();

            line.append("  [")
                .append(diagnostic.phase())
                .append("] ")
                .append(diagnostic.message());

            if (diagnostic.hasElapsedTime()) {

                line.append(" (")
                    .append(
                            String.format(
                                    "%.3f ms",
                                    diagnostic.elapsedMillis()
                            )
                    )
                    .append(")");
            }

            System.err.println(
                    line
            );

            if (diagnostic.cause() != null) {

                diagnostic.cause()
                          .printStackTrace(
                                  System.err
                          );
            }
        }

        System.err.println();
    }

    private List<String> missingDependencies(
            BlockPackage blockPackage,
            Set<String> loadedNames) {

        List<String> missing =
                new ArrayList<>();

        for (String dependency :
                blockPackage.dependencies()) {

            if (!loadedNames.contains(
                    dependency
            )) {

                missing.add(
                        dependency
                );
            }
        }

        return missing;
    }

    private void printDependencyCycles(
            List<BlockPackage> stranded) {

        Set<String> reported =
                new HashSet<>();

        for (BlockPackage first :
                stranded) {

            for (String dependency :
                    first.dependencies()) {

                BlockPackage second = null;

                for (BlockPackage candidate :
                        stranded) {

                    if (candidate.name().equals(
                            dependency
                    )) {

                        second = candidate;
                        break;
                    }
                }

                if (second == null) {
                    continue;
                }

                if (!second.dependencies().contains(
                        first.name()
                )) {

                    continue;
                }

                String firstName =
                        first.name();

                String secondName =
                        second.name();

                String key =
                        firstName.compareTo(secondName) < 0
                                ? firstName
                                    + "\0"
                                    + secondName
                                : secondName
                                    + "\0"
                                    + firstName;

                if (!reported.add(key)) {
                    continue;
                }

                System.err.println();
                System.err.println(
                        "[BLOCK DEPENDENCY] Blocks "
                        + firstName
                        + " and "
                        + secondName
                        + " cannot load due to "
                        + "cyclical dependencies."
                );
            }
        }
    }
    private URL[] blockClasspath(File blockJar)
            throws IOException {

        List<URL> urls =
                new ArrayList<>();

        /*
         * The Block's own JAR always comes first.
         */
        urls.add(
                blockJar.toURI().toURL()
        );

        /*
         * A Block may bring its own libraries:
         *
         * block/
         * ├── block.jar
         * └── lib/
         *     ├── whatever.jar
         *     └── crimes.jar
         *
         * Library ordering is deterministic but carries no semantic
         * dependency meaning.
         */
        File blockDirectory =
                blockJar.getParentFile();

        File libDirectory =
                new File(
                        blockDirectory,
                        "lib"
                );

        if (!libDirectory.isDirectory()) {
            return urls.toArray(URL[]::new);
        }

        File[] libraries =
                libDirectory.listFiles(
                        file ->
                                file.isFile()
                                && file.getName()
                                       .toLowerCase()
                                       .endsWith(".jar")
                );

        if (libraries == null) {
            throw new IOException(
                    "Could not enumerate Block library directory: "
                    + libDirectory.getAbsolutePath()
            );
        }

        Arrays.sort(
                libraries,
                Comparator.comparing(
                        File::getName,
                        String.CASE_INSENSITIVE_ORDER
                )
        );

        for (File library : libraries) {

            urls.add(
                    library.toURI().toURL()
            );
        }

        return urls.toArray(URL[]::new);
    }
    private BlockPhase phaseOf(
            BlockPackage blockPackage) {

        return switch (blockPackage.type) {

            case GRAVE ->
                BlockPhase.GRAVE;

            case TOMBSTONE ->
                BlockPhase.TOMBSTONE;

            case LAZARUS ->
                BlockPhase.LAZARUS;
        };
    }

    private String identity(
            Object object) {

        if (object == null) {
            return "bootstrap";
        }

        return object.getClass().getName()
                + "@"
                + Integer.toHexString(
                        System.identityHashCode(
                                object
                        )
                );
    }
}
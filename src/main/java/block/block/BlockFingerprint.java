package block.block;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public final class BlockFingerprint {

    public static final String ALGORITHM =
            "SHA-512";

    private BlockFingerprint() {
    }

    public static String fingerprint(
            BlockPackage blockPackage)
            throws IOException {

        return fingerprintDirectory(
                blockPackage.directory
        );
    }

    public static String fingerprintDirectory(
            File directory)
            throws IOException {

        File root =
                directory.getCanonicalFile();

        if (!root.isDirectory()) {
            throw new IllegalArgumentException(
                    "Block package is not a directory: "
                    + root.getAbsolutePath()
            );
        }

        List<FileEntry> entries =
                new ArrayList<>();

        collect(
                root,
                root,
                entries
        );

        entries.sort(
                Comparator.comparing(
                        FileEntry::path
                )
        );

        MessageDigest packageDigest =
                digest();

        for (FileEntry entry : entries) {

            /*
             * Length-prefix the path rather than relying on a
             * delimiter that could theoretically occur in it.
             */
            byte[] pathBytes =
                    entry.path()
                            .getBytes(
                                    StandardCharsets.UTF_8
                            );

            updateLong(
                    packageDigest,
                    pathBytes.length
            );

            packageDigest.update(
                    pathBytes
            );

            updateLong(
                    packageDigest,
                    entry.length()
            );

            packageDigest.update(
                    entry.digest()
            );
        }

        return hex(
                packageDigest.digest()
        );
    }

    private static void collect(
            File root,
            File current,
            List<FileEntry> entries)
            throws IOException {

        File[] children =
                current.listFiles();

        if (children == null) {
            throw new IOException(
                    "Could not enumerate Block package directory: "
                    + current.getAbsolutePath()
            );
        }

        for (File child : children) {

            File canonical =
                    child.getCanonicalFile();

            if (!isInside(root, canonical)) {
                throw new IOException(
                        "Block package path escapes package root: "
                        + child.getAbsolutePath()
                );
            }

            if (canonical.isDirectory()) {

                collect(
                        root,
                        canonical,
                        entries
                );

                continue;
            }

            if (!canonical.isFile()) {
                continue;
            }

            String relative =
                    root.toPath()
                            .relativize(
                                    canonical.toPath()
                            )
                            .toString()
                            .replace(
                                    File.separatorChar,
                                    '/'
                            );

            if (relative.isBlank()
                    || relative.startsWith("/")
                    || relative.equals("..")
                    || relative.startsWith("../")
                    || relative.contains("/../")) {

                throw new IOException(
                        "Invalid Block package path: "
                        + relative
                );
            }

            entries.add(
                    new FileEntry(
                            relative,
                            canonical.length(),
                            hashFile(canonical)
                    )
            );
        }
    }

    private static boolean isInside(
            File root,
            File child)
            throws IOException {

        String rootPath =
                root.getCanonicalPath();

        String childPath =
                child.getCanonicalPath();

        if (childPath.equals(rootPath)) {
            return true;
        }

        return childPath.startsWith(
                rootPath
                + File.separator
        );
    }

    private static byte[] hashFile(
            File file)
            throws IOException {

        MessageDigest digest =
                digest();

        byte[] buffer =
                new byte[8192];

        try (FileInputStream input =
                new FileInputStream(file)) {

            int read;

            while ((read = input.read(buffer))
                    != -1) {

                digest.update(
                        buffer,
                        0,
                        read
                );
            }
        }

        return digest.digest();
    }

    private static MessageDigest digest() {

        try {
            return MessageDigest.getInstance(
                    ALGORITHM
            );

        } catch (NoSuchAlgorithmException ex) {

            /*
             * SHA-512 is required by every Java implementation.
             * If this happens, the JVM has considerably larger
             * problems than the Block loader.
             */
            throw new IllegalStateException(
                    "JVM does not provide "
                    + ALGORITHM,
                    ex
            );
        }
    }

    private static void updateLong(
            MessageDigest digest,
            long value) {

        for (int shift = 56;
                shift >= 0;
                shift -= 8) {

            digest.update(
                    (byte) (
                            value >>> shift
                    )
            );
        }
    }

    private static String hex(
            byte[] bytes) {

        StringBuilder builder =
                new StringBuilder(
                        bytes.length * 2
                );

        for (byte value : bytes) {
            builder.append(
                    String.format(
                            "%02x",
                            value & 0xff
                    )
            );
        }

        return builder.toString();
    }

    private record FileEntry(
            String path,
            long length,
            byte[] digest) {
    }
}
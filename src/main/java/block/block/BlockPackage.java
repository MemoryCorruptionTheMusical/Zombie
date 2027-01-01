package block.block;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class BlockPackage {

    public final File directory;
    public final File manifestFile;
    public final BlockManifest manifest;
    public final BlockType type;

    private final List<BlockDiagnostic> diagnostics =
            new ArrayList<>();

    public BlockPackage(
            File directory,
            File manifestFile,
            BlockManifest manifest,
            BlockType type) {

        this.directory = directory;
        this.manifestFile = manifestFile;
        this.manifest = manifest;
        this.type = type;
    }

    public String name() {
        return manifest.name;
    }

    public List<String> dependencies() {

        if (manifest.dependencies == null) {
            return Collections.emptyList();
        }

        return Collections.unmodifiableList(
                manifest.dependencies
        );
    }

    public void addDiagnostic(
            BlockPhase phase,
            String message) {

        diagnostics.add(
                new BlockDiagnostic(
                        phase,
                        message
                )
        );
    }

    public void addDiagnostic(
            BlockPhase phase,
            String message,
            Throwable cause) {

        diagnostics.add(
                new BlockDiagnostic(
                        phase,
                        message,
                        cause
                )
        );
    }

    public void addDiagnostic(
            BlockPhase phase,
            String message,
            long elapsedNanos) {

        diagnostics.add(
                new BlockDiagnostic(
                        phase,
                        message,
                        elapsedNanos
                )
        );
    }

    public void addDiagnostic(
            BlockPhase phase,
            String message,
            Throwable cause,
            long elapsedNanos) {

        diagnostics.add(
                new BlockDiagnostic(
                        phase,
                        message,
                        cause,
                        elapsedNanos
                )
        );
    }

    public List<BlockDiagnostic> diagnostics() {
        return Collections.unmodifiableList(
                diagnostics
        );
    }
}
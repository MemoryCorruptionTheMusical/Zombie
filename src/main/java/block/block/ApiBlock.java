package block.block;

import block.block.BlockStatus;
import java.io.File;
import java.util.LinkedHashMap;
import java.util.Map;

public abstract class ApiBlock {

    public String name;
    public BlockStatus status = BlockStatus.LOADED;
    public Throwable failure;
    public File directory;
    public BlockPackage sourcePackage;
    Runnable releasePackage = () -> {};

    public final void closePackage() {
        var release = releasePackage;
        releasePackage = () -> {};
        release.run();
    }

    /*
     * Named target mappings declared by block.json.
     *
     * These are paths relative to the Block directory.
     *
     * The Block does not select one here. Selection belongs
     * to the BlockContext attached to an AppInstance.
     */
    public Map<String, String> targets =
            new LinkedHashMap<>();

    public ApiBlock(String name) {
        this.name = name;
    }

    public abstract void attach(BlockContext context)
            throws Exception;

    @Override
    public String toString() {
        return "ApiBlock[" + name + ", " + status + "]";
    }

    public File file(String path) {
        if (directory == null) {
            throw new IllegalStateException(
                    "Block has no installation directory"
            );
        }

        return new File(directory, path);
    }

    public boolean hasTarget(String name) {
        return targets.containsKey(name);
    }

    public File targetFile(String name) {
        String path = targets.get(name);

        if (path == null) {
            throw new IllegalArgumentException(
                    "Block '" + this.name
                    + "' does not declare target '"
                    + name + "'"
            );
        }

        return file(path);
    }
}
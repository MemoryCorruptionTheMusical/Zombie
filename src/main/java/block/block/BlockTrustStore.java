package block.block;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

public class BlockTrustStore {
    
    //DISCLAIMER / CAVEAT EMPTOR / WARNING
    //The trust store can be compromised by trusted code.
    //The trust store ONLY protects you against new blocks
    //And only if none of your current trusted blocks contain
    //code that tampers with this system. It is not difficult to 
    //bypass this system if your code is trusted by it. It only
    //exists to put a lock on your glass window.

    private final File file;

    private TrustFile data =
            new TrustFile();

    public BlockTrustStore(
            File file) {

        this.file = file;
    }

    public void load()
            throws IOException {

        if (!file.isFile()) {
            data = new TrustFile();
            return;
        }

        try (FileReader reader =
                new FileReader(file)) {

            TrustFile loaded =
                    new Gson().fromJson(
                            reader,
                            TrustFile.class
                    );

            data =
                    loaded == null
                    ? new TrustFile()
                    : loaded;

            if (data.blocks == null) {
                data.blocks =
                        new LinkedHashMap<>();
            }
        }
    }

    public boolean trusts(
            String blockName,
            String fingerprint) {

        TrustEntry entry =
                data.blocks.get(
                        blockName
                );

        if (entry == null) {
            return false;
        }

        return BlockFingerprint.ALGORITHM.equals(
                entry.algorithm
        )
                && fingerprint.equals(
                        entry.fingerprint
                );
    }

    public TrustEntry entry(
            String blockName) {

        return data.blocks.get(
                blockName
        );
    }

    public void trust(
            String blockName,
            String fingerprint)
            throws IOException {

        TrustEntry entry =
                new TrustEntry();

        entry.algorithm =
                BlockFingerprint.ALGORITHM;

        entry.fingerprint =
                fingerprint;

        data.blocks.put(
                blockName,
                entry
        );

        save();
    }

    public void save()
            throws IOException {

        File parent =
                file.getAbsoluteFile()
                        .getParentFile();

        if (parent != null
                && !parent.exists()
                && !parent.mkdirs()) {

            throw new IOException(
                    "Could not create trust store directory: "
                    + parent.getAbsolutePath()
            );
        }

        Gson gson =
                new GsonBuilder()
                        .setPrettyPrinting()
                        .create();

        try (FileWriter writer =
                new FileWriter(file)) {

            gson.toJson(
                    data,
                    writer
            );
        }
    }

    public static class TrustEntry {

        public String algorithm;
        public String fingerprint;
    }

    private static class TrustFile {

        public int version = 1;

        public Map<String, TrustEntry> blocks =
                new LinkedHashMap<>();
    }
}
package block.resolver;

import com.google.gson.Gson;
import java.io.File;
import java.io.FileReader;

public class ObfuscationMapLoader {

    public Gson gson =
    new Gson();

    public ObfuscationMap load(File file)
    throws Exception {

        try (FileReader reader =
            new FileReader(file)) {

            return gson.fromJson(
                reader,
                ObfuscationMap.class
            );
        }
    }
}

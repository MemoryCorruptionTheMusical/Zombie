package block.block;

import com.google.gson.Gson;
import java.io.File;
import java.io.FileReader;

public class BlockDefinitionLoader {

    public Gson gson =
    new Gson();

    public BlockDefinition load(File file)
    throws Exception {

        try (FileReader reader =
            new FileReader(file)) {

            return gson.fromJson(
                reader,
                BlockDefinition.class
            );
        }
    }
}

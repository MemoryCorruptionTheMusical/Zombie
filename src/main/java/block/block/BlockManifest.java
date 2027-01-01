package block.block;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import com.google.gson.JsonElement;

public class BlockManifest {

    public String name;
    public String entry;
    public String jar;
    public String definition;
    public String type = "java";
    public JsonElement nirvana;
    
    /*
     * Package-level load prerequisites.
     *
     * Dependencies constrain eligibility to load.
     * They do not establish a permanent runtime
     * relationship between Blocks.
     */
    public List<String> dependencies =
            new ArrayList<>();

    /*
     * Named physical mappings this Block knows how to wear.
     *
     * Example:
     *
     * "targets": {
     *     "example": "maps/example.json"
     * }
     */
    public Map<String, String> targets =
            new LinkedHashMap<>();

    public BlockManifest() {
    }
}

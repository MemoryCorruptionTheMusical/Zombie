package block.resolver;

import java.util.LinkedHashMap;
import java.util.Map;

public class ObfuscationMap {

    public String target;

    public Map<String, String> classes =
    new LinkedHashMap<>();

    public Map<String, String> fields =
    new LinkedHashMap<>();

    public Map<String, String> methods =
    new LinkedHashMap<>();
}

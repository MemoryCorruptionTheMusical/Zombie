package block.block;

import java.util.LinkedHashMap;
import java.util.Map;

public class BlockDefinition {

    public String block;

    public Map<String, ClassDefinition> classes =
    new LinkedHashMap<>();

    public static class ClassDefinition {

        public String name;

        public Map<String, FieldDefinition> fields =
        new LinkedHashMap<>();

        public Map<String, MethodDefinition> methods =
        new LinkedHashMap<>();
    }

    public static class FieldDefinition {

        public String name;
        public String type;
        public Boolean isStatic;
    }

    public static class MethodDefinition {

        public String name;
        public String returns;
        public String[] parameters;
        public Boolean isStatic;
    }
}

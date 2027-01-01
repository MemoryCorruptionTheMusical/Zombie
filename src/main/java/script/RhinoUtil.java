package script;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;
import org.mozilla.javascript.BaseFunction;
import org.mozilla.javascript.Context;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;

public class RhinoUtil {

    public Scriptable scope;
    public java.util.function.Consumer<String> printOutput;

    public RhinoUtil() {
        Context cx = Context.enter();

        try {
            scope = cx.initStandardObjects();

            // Make the Rhino utility itself available to scripts.
            ScriptableObject.putProperty(
                scope,
                "rhino",
                Context.javaToJS(this, scope)
            );

            registerDefaults();

        } finally {
            Context.exit();
        }
    }

    public interface RhinoFunction {
        public Object call(Object[] args) throws Exception;
    }

    public void function(String name, RhinoFunction callback) {
        function(name, new BaseFunction() {
                @Override
                public Object call(
                Context cx,
                Scriptable scope,
                Scriptable thisObj,
                Object[] args) {

                    try {
                        Object result = callback.call(args);

                        if (result == null) {
                            return null;
                    }

                        return Context.javaToJS(result, scope);

                } catch (Exception ex) {
                        throw Context.throwAsScriptRuntimeEx(ex);
                }
            }
        });
    }
    public Object jsObject(
        Map<String, Object> properties) {

        Context cx = Context.enter();

        try {
            Scriptable object =
            cx.newObject(scope);

            for (Map.Entry<String, Object> entry
                    : properties.entrySet()) {

                ScriptableObject.putProperty(
                    object,
                    entry.getKey(),
                    Context.javaToJS(
                    entry.getValue(),
                    scope
                )
                );
            }

            return object;

        } finally {
            Context.exit();
        }
    }
    public Scriptable object() {

        Context cx = Context.enter();

        try {
            return cx.newObject(scope);

        } finally {
            Context.exit();
        }
    }

    public void property(
        Scriptable object,
        String name,
        Object value) {

        Context cx = Context.enter();

        try {
            Object jsValue =
            value instanceof Scriptable
                ? value
                : Context.javaToJS(
                value,
                scope
            );

            ScriptableObject.putProperty(
                object,
                name,
                jsValue
            );

        } finally {
            Context.exit();
        }
    }
    public void registerDefaults() {
        function("print", new BaseFunction() {
                @Override
                public Object call(
                Context cx,
                Scriptable scope,
                Scriptable thisObj,
                Object[] args) {

                    StringBuilder out = new StringBuilder();

                    for (int i = 0; i < args.length; i++) {
                        if (i > 0) {
                            out.append(" ");
                    }

                        out.append(Context.toString(args[i]));
                }

                    print(out.toString());

                    return Context.getUndefinedValue();
            }
        });
        function("clear", new BaseFunction() {
                @Override
                public Object call(
                Context cx,
                Scriptable scope,
                Scriptable thisObj,
                Object[] args) {

                    clearConsole();

                    return Context.getUndefinedValue();
            }
        });
        function("printObj", new BaseFunction() {
                @Override
                public Object call(
                Context cx,
                Scriptable scope,
                Scriptable thisObj,
                Object[] args) {

                    if (args.length == 0) {
                        System.out.println("null");
                        return Context.getUndefinedValue();
                }

                    Object object = Context.jsToJava(args[0], Object.class);

                    print(toJson(
                    object,
                    0,
                    3,
                    new IdentityHashMap<>()
                ));

                    return Context.getUndefinedValue();
            }
        });
    }
    public String toJson(
        Object object,
        int depth,
        int maxDepth,
        IdentityHashMap<Object, Boolean> visited) {
        if (object instanceof Class<?> clazz) {
            return classToJson(clazz, depth, maxDepth, visited);
        }
        if (object == null) {
            return "null";
        }

        if (object instanceof String || object instanceof Character) {
            return "\"" + escapeJson(object.toString()) + "\"";
        }

        if (object instanceof Number || object instanceof Boolean) {
            return object.toString();
        }

        if (object.getClass().isEnum()) {
            return "\"" + escapeJson(object.toString()) + "\"";
        }

        if (depth >= maxDepth) {
            return "\"<" + object.getClass().getName() + ">\"";
        }

        if (visited.containsKey(object)) {
            return "\"<circular>\"";
        }

        visited.put(object, true);

        try {
            Class<?> type = object.getClass();

            if (type.isArray()) {
                StringBuilder out = new StringBuilder("[\n");

                int length = Array.getLength(object);

                for (int i = 0; i < length; i++) {
                    indent(out, depth + 1);

                    out.append(toJson(
                        Array.get(object, i),
                        depth + 1,
                        maxDepth,
                        visited
                    ));

                    if (i < length - 1) {
                        out.append(",");
                    }

                    out.append("\n");
                }

                indent(out, depth);
                out.append("]");

                return out.toString();
            }

            if (object instanceof Collection<?> collection) {
                StringBuilder out = new StringBuilder("[\n");

                int i = 0;

                for (Object item : collection) {
                    indent(out, depth + 1);

                    out.append(toJson(
                        item,
                        depth + 1,
                        maxDepth,
                        visited
                    ));

                    if (++i < collection.size()) {
                        out.append(",");
                    }

                    out.append("\n");
                }

                indent(out, depth);
                out.append("]");

                return out.toString();
            }

            if (object instanceof Map<?, ?> map) {
                StringBuilder out = new StringBuilder("{\n");

                int i = 0;

                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    indent(out, depth + 1);

                    out.append("\"")
                        .append(escapeJson(String.valueOf(entry.getKey())))
                        .append("\": ");

                    out.append(toJson(
                        entry.getValue(),
                        depth + 1,
                        maxDepth,
                        visited
                    ));

                    if (++i < map.size()) {
                        out.append(",");
                    }

                    out.append("\n");
                }

                indent(out, depth);
                out.append("}");

                return out.toString();
            }

            return objectToJson(
                object,
                depth,
                maxDepth,
                visited
            );

        } finally {
            visited.remove(object);
        }
    }
    public void setPrintOutput(
        java.util.function.Consumer<String> printOutput) {
        this.printOutput = printOutput;
    }

    public void print(String value) {
        if (printOutput != null) {
            printOutput.accept(value);
        } else {
            System.out.println(value);
        }
    }
    public String classToJson(
        Class<?> clazz,
        int depth,
        int maxDepth,
        IdentityHashMap<Object, Boolean> visited) {

        StringBuilder out = new StringBuilder("{\n");

        indent(out, depth + 1);
        out.append("\"class\": \"")
            .append(escapeJson(clazz.getName()))
            .append("\",\n");

        indent(out, depth + 1);
        out.append("\"superclass\": ");

        if (clazz.getSuperclass() != null) {
            out.append("\"")
                .append(escapeJson(clazz.getSuperclass().getName()))
                .append("\"");
        } else {
            out.append("null");
        }

        out.append(",\n");

        indent(out, depth + 1);
        out.append("\"fields\": [\n");

        Field[] fields = clazz.getDeclaredFields();

        for (int i = 0; i < fields.length; i++) {
            Field field = fields[i];

            indent(out, depth + 2);

            out.append("\"")
                .append(escapeJson(field.getType().getTypeName()))
                .append(" ")
                .append(escapeJson(field.getName()))
                .append("\"");

            if (i < fields.length - 1) {
                out.append(",");
            }

            out.append("\n");
        }

        indent(out, depth + 1);
        out.append("],\n");

        indent(out, depth + 1);
        out.append("\"methods\": [\n");

        var methods = clazz.getDeclaredMethods();

        for (int i = 0; i < methods.length; i++) {
            indent(out, depth + 2);

            out.append("\"")
                .append(escapeJson(methods[i].toString()))
                .append("\"");

            if (i < methods.length - 1) {
                out.append(",");
            }

            out.append("\n");
        }

        indent(out, depth + 1);
        out.append("]\n");

        indent(out, depth);
        out.append("}");

        return out.toString();
    }
    public Runnable clearConsole;

    public void setClearConsole(Runnable clearConsole) {
        this.clearConsole = clearConsole;
    }

    public void clearConsole() {
        if (clearConsole != null) {
            clearConsole.run();
        }
    }
    public String objectToJson(
        Object object,
        int depth,
        int maxDepth,
        IdentityHashMap<Object, Boolean> visited) {

        StringBuilder out = new StringBuilder("{\n");

        Class<?> type = object.getClass();
        boolean first = true;

        while (type != null) {

            for (Field field : type.getDeclaredFields()) {

                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }

                try {
                    field.setAccessible(true);

                    if (!first) {
                        out.append(",\n");
                    }

                    first = false;

                    indent(out, depth + 1);

                    out.append("\"")
                        .append(escapeJson(field.getName()))
                        .append("\": ");

                    out.append(toJson(
                        field.get(object),
                        depth + 1,
                        maxDepth,
                        visited
                    ));

                } catch (Throwable ex) {

                    if (!first) {
                        out.append(",\n");
                    }

                    first = false;

                    indent(out, depth + 1);

                    out.append("\"")
                        .append(escapeJson(field.getName()))
                        .append("\": ")
                        .append("\"<")
                        .append(escapeJson(ex.getClass().getSimpleName()))
                        .append(">\"");
                }
            }

            type = type.getSuperclass();
        }

        out.append("\n");
        indent(out, depth);
        out.append("}");

        return out.toString();
    }

    public void indent(StringBuilder out, int depth) {
        out.append("  ".repeat(depth));
    }

    public String escapeJson(String value) {
        return value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t");
    }
    public void put(String name, Object object) {
        Context cx = Context.enter();

        try {
            ScriptableObject.putProperty(
                scope,
                name,
                Context.javaToJS(object, scope)
            );

        } finally {
            Context.exit();
        }
    }

    public void function(String name, BaseFunction function) {
        Context cx = Context.enter();

        try {
            ScriptableObject.putProperty(
                scope,
                name,
                function
            );

        } finally {
            Context.exit();
        }
    }

    public Object eval(String source) {
        return eval(source, "<console>");
    }

    public Object eval(String source, String sourceName) {
        Context cx = Context.enter();

        try {
            return cx.evaluateString(
                scope,
                source,
                sourceName,
                1,
                null
            );

        } finally {
            Context.exit();
        }
    }

    public Object load(String filename) throws IOException {
        return load(new File(filename));
    }

    public Object load(File file) throws IOException {
        String source = Files.readString(
            file.toPath(),
            StandardCharsets.UTF_8
        );

        return eval(
            source,
            file.getPath()
        );
    }
}

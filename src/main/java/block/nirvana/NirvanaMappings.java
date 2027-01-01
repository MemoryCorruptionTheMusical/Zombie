package block.nirvana;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

public final class NirvanaMappings {

    private final Map<String, String> classes;
    private final Map<MemberKey, MemberKey> fields;
    private final Map<MemberKey, MemberKey> methods;

    private NirvanaMappings(
            Map<String, String> classes,
            Map<MemberKey, MemberKey> fields,
            Map<MemberKey, MemberKey> methods) {

        this.classes =
                Collections.unmodifiableMap(classes);

        this.fields =
                Collections.unmodifiableMap(fields);

        this.methods =
                Collections.unmodifiableMap(methods);
    }

    public static NirvanaMappings empty() {

        return new NirvanaMappings(
                new LinkedHashMap<>(),
                new LinkedHashMap<>(),
                new LinkedHashMap<>()
        );
    }

    public static NirvanaMappings parse(
            JsonElement element) {

        if (element == null
                || element.isJsonNull()) {

            return empty();
        }

        if (!element.isJsonObject()) {

            throw new IllegalArgumentException(
                    "nirvana must be a JSON object"
            );
        }

        JsonObject root =
                element.getAsJsonObject();

        Map<String, String> classes =
                new LinkedHashMap<>();

        Map<MemberKey, MemberKey> fields =
                new LinkedHashMap<>();

        Map<MemberKey, MemberKey> methods =
                new LinkedHashMap<>();

        boolean structured =
                root.has("classes")
                || root.has("fields")
                || root.has("methods");

        /*
         * Backwards compatibility with Nirvana 1A:
         *
         * "nirvana": {
         *     "old/Class": "new/Class"
         * }
         */
        if (!structured) {

            readClassMappings(
                    root,
                    classes
            );

            return new NirvanaMappings(
                    classes,
                    fields,
                    methods
            );
        }

        if (root.has("classes")) {

            readClassMappings(
                    requireObject(
                            root,
                            "classes"
                    ),
                    classes
            );
        }

        if (root.has("fields")) {

            readMemberMappings(
                    requireObject(
                            root,
                            "fields"
                    ),
                    fields
            );
        }

        if (root.has("methods")) {

            readMemberMappings(
                    requireObject(
                            root,
                            "methods"
                    ),
                    methods
            );
        }

        return new NirvanaMappings(
                classes,
                fields,
                methods
        );
    }

    public boolean isEmpty() {

        return classes.isEmpty()
                && fields.isEmpty()
                && methods.isEmpty();
    }

    public Map<String, String> classes() {
        return classes;
    }

    public MemberKey field(
            String owner,
            String name,
            String descriptor) {

        return fields.get(
                new MemberKey(
                        normalizeClass(owner),
                        name,
                        descriptor
                )
        );
    }

    public MemberKey method(
            String owner,
            String name,
            String descriptor) {

        return methods.get(
                new MemberKey(
                        normalizeClass(owner),
                        name,
                        descriptor
                )
        );
    }

    private static JsonObject requireObject(
            JsonObject root,
            String name) {

        JsonElement value =
                root.get(name);

        if (value == null
                || value.isJsonNull()) {

            return new JsonObject();
        }

        if (!value.isJsonObject()) {

            throw new IllegalArgumentException(
                    "nirvana."
                    + name
                    + " must be a JSON object"
            );
        }

        return value.getAsJsonObject();
    }

    private static void readClassMappings(
            JsonObject object,
            Map<String, String> output) {

        for (Map.Entry<String, JsonElement> entry :
                object.entrySet()) {

            if (!entry.getValue()
                    .isJsonPrimitive()
                    || !entry.getValue()
                    .getAsJsonPrimitive()
                    .isString()) {

                throw new IllegalArgumentException(
                        "Nirvana class mapping for "
                        + entry.getKey()
                        + " must be a string"
                );
            }

            output.put(
                    normalizeClass(
                            entry.getKey()
                    ),
                    normalizeClass(
                            entry.getValue()
                                    .getAsString()
                    )
            );
        }
    }

    private static void readMemberMappings(
            JsonObject object,
            Map<MemberKey, MemberKey> output) {

        for (Map.Entry<String, JsonElement> entry :
                object.entrySet()) {

            if (!entry.getValue()
                    .isJsonPrimitive()
                    || !entry.getValue()
                    .getAsJsonPrimitive()
                    .isString()) {

                throw new IllegalArgumentException(
                        "Nirvana member mapping for "
                        + entry.getKey()
                        + " must be a string"
                );
            }

            MemberKey from =
                    MemberKey.parse(
                            entry.getKey()
                    );

            MemberKey to =
                    MemberKey.parse(
                            entry.getValue()
                                    .getAsString()
                    );

            output.put(
                    from,
                    to
            );
        }
    }

    private static String normalizeClass(
            String name) {

        return name
                .trim()
                .replace(
                        '.',
                        '/'
                );
    }

    public record MemberKey(
            String owner,
            String name,
            String descriptor) {

        public static MemberKey parse(
                String text) {

            int descriptorStart =
                    text.indexOf(':');

            if (descriptorStart < 0) {

                throw new IllegalArgumentException(
                        "Invalid Nirvana member mapping: "
                        + text
                        + " (missing descriptor)"
                );
            }

            String memberPart =
                    text.substring(
                            0,
                            descriptorStart
                    );

            String descriptor =
                    text.substring(
                            descriptorStart + 1
                    );

            int memberSeparator =
                    memberPart.lastIndexOf('.');

            if (memberSeparator < 0) {

                throw new IllegalArgumentException(
                        "Invalid Nirvana member mapping: "
                        + text
                        + " (missing owner)"
                );
            }

            String owner =
                    memberPart.substring(
                            0,
                            memberSeparator
                    );

            String name =
                    memberPart.substring(
                            memberSeparator + 1
                    );

            if (owner.isBlank()
                    || name.isBlank()
                    || descriptor.isBlank()) {

                throw new IllegalArgumentException(
                        "Invalid Nirvana member mapping: "
                        + text
                );
            }

            return new MemberKey(
                    normalizeClass(owner),
                    name,
                    descriptor
            );
        }
    }
}
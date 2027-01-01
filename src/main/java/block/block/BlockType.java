package block.block;

import java.util.Locale;

public enum BlockType {

    GRAVE,
    TOMBSTONE,
    LAZARUS;

    public static BlockType fromManifest(String type) {

        /*
         * Historical behavior:
         *
         * An omitted type has always meant "java".
         * Java is now an alias for TOMBSTONE.
         */
        if (type == null || type.isBlank()) {
            return TOMBSTONE;
        }

        return switch (
                type.trim().toLowerCase(Locale.ROOT)
        ) {

            case "java", "tombstone" ->
                TOMBSTONE;

            case "core", "grave" ->
                GRAVE;

            case "proteus", "lazarus" ->
                LAZARUS;

            default ->
                throw new IllegalArgumentException(
                        "Unknown block type: " + type
                );
        };
    }
}
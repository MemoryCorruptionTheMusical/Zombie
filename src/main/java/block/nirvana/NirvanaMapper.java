package block.nirvana;

import block.nirvana.NirvanaMappings.MemberKey;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class NirvanaMapper {

    private static final int CLASS_MAGIC =
            0xCAFEBABE;

    private final NirvanaMappings mappings;

    public NirvanaMapper(
            NirvanaMappings mappings) {

        this.mappings =
                mappings == null
                ? NirvanaMappings.empty()
                : mappings;
    }

    public boolean isEmpty() {
        return mappings.isEmpty();
    }

    public byte[] map(
            byte[] classBytes)
            throws IOException {

        if (isEmpty()) {
            return classBytes;
        }

        try (
            DataInputStream input =
                    new DataInputStream(
                            new ByteArrayInputStream(
                                    classBytes
                            )
                    )
        ) {

            int magic =
                    input.readInt();

            if (magic != CLASS_MAGIC) {

                throw new IOException(
                        "Invalid Java class magic: 0x"
                        + Integer.toHexString(magic)
                );
            }

            int minor =
                    input.readUnsignedShort();

            int major =
                    input.readUnsignedShort();

            int constantPoolCount =
                    input.readUnsignedShort();

            List<CpEntry> pool =
                    new ArrayList<>();

            /*
             * Constant pool index zero does not exist,
             * but keeping a null there makes JVM indexes
             * line up naturally with List indexes.
             */
            pool.add(null);

            for (int index = 1;
                    index < constantPoolCount;
                    index++) {

                int tag =
                        input.readUnsignedByte();

                CpEntry entry =
                        readEntry(
                                tag,
                                input
                        );

                pool.add(entry);

                if (tag == 5
                        || tag == 6) {

                    /*
                     * Long and Double consume two CP indexes.
                     */
                    pool.add(null);
                    index++;
                }
            }

            byte[] remainder =
                    input.readAllBytes();

            /*
             * Member mappings come first.
             *
             * This lets us inspect the original owner/name/
             * descriptor identities before broad class-name
             * rewriting occurs.
             */
            remapMemberReferences(pool);

            /*
             * Then perform class-level compatibility mapping.
             */
            remapClasses(pool);

            ByteArrayOutputStream bytes =
                    new ByteArrayOutputStream(
                            classBytes.length + 256
                    );

            try (
                DataOutputStream output =
                        new DataOutputStream(bytes)
            ) {

                output.writeInt(magic);
                output.writeShort(minor);
                output.writeShort(major);

                output.writeShort(
                        pool.size()
                );

                for (int index = 1;
                        index < pool.size();
                        index++) {

                    CpEntry entry =
                            pool.get(index);

                    if (entry == null) {
                        continue;
                    }

                    entry.write(output);
                }

                output.write(remainder);
                output.flush();
            }

            return bytes.toByteArray();
        }
    }

    private void remapMemberReferences(
            List<CpEntry> pool)
            throws IOException {

        /*
         * Only iterate over the pool that existed before
         * remapping. Helpers may append new constants.
         */
        int originalSize =
                pool.size();

        for (int index = 1;
                index < originalSize;
                index++) {

            CpEntry entry =
                    pool.get(index);

            if (!(entry instanceof RefEntry ref)) {
                continue;
            }

            boolean field =
                    ref.tag == 9;

            boolean method =
                    ref.tag == 10
                    || ref.tag == 11;

            if (!field && !method) {
                continue;
            }

            String owner =
                    className(
                            pool,
                            ref.classIndex
                    );

            NameAndTypeEntry nat =
                    nameAndType(
                            pool,
                            ref.nameAndTypeIndex
                    );

            String name =
                    utf8(
                            pool,
                            nat.nameIndex
                    );

            String descriptor =
                    utf8(
                            pool,
                            nat.descriptorIndex
                    );

            MemberKey replacement;

            if (field) {

                replacement =
                        mappings.field(
                                owner,
                                name,
                                descriptor
                        );

            } else {

                replacement =
                        mappings.method(
                                owner,
                                name,
                                descriptor
                        );
            }

            if (replacement == null) {
                continue;
            }

            int classIndex =
                    ensureClass(
                            pool,
                            replacement.owner()
                    );

            int nameIndex =
                    ensureUtf8(
                            pool,
                            replacement.name()
                    );

            int descriptorIndex =
                    ensureUtf8(
                            pool,
                            replacement.descriptor()
                    );

            int nameAndTypeIndex =
                    ensureNameAndType(
                            pool,
                            nameIndex,
                            descriptorIndex
                    );

            ref.classIndex =
                    classIndex;

            ref.nameAndTypeIndex =
                    nameAndTypeIndex;
        }
    }

    private void remapClasses(
            List<CpEntry> pool) {

        if (mappings.classes().isEmpty()) {
            return;
        }

        /*
         * Class names also occur inside descriptors and
         * signatures, so class mapping intentionally operates
         * on UTF8 constants.
         *
         * Member names are NOT handled this way.
         */
        for (CpEntry entry : pool) {

            if (!(entry instanceof Utf8Entry utf)) {
                continue;
            }

            String value =
                    utf.value;

            for (Map.Entry<String, String> mapping :
                    mappings.classes()
                            .entrySet()) {

                value =
                        value.replace(
                                mapping.getKey(),
                                mapping.getValue()
                        );
            }

            utf.value =
                    value;
        }
    }

    private static CpEntry readEntry(
            int tag,
            DataInputStream input)
            throws IOException {

        return switch (tag) {

            case 1 ->
                new Utf8Entry(
                        input.readUTF()
                );

            case 3, 4 ->
                new RawEntry(
                        tag,
                        input.readNBytes(4)
                );

            case 5, 6 ->
                new RawEntry(
                        tag,
                        input.readNBytes(8)
                );

            case 7 ->
                new ClassEntry(
                        input.readUnsignedShort()
                );

            case 8, 16, 19, 20 ->
                new RawEntry(
                        tag,
                        input.readNBytes(2)
                );

            case 9, 10, 11 ->
                new RefEntry(
                        tag,
                        input.readUnsignedShort(),
                        input.readUnsignedShort()
                );

            case 12 ->
                new NameAndTypeEntry(
                        input.readUnsignedShort(),
                        input.readUnsignedShort()
                );

            case 15 ->
                new RawEntry(
                        tag,
                        input.readNBytes(3)
                );

            case 17, 18 ->
                new RawEntry(
                        tag,
                        input.readNBytes(4)
                );

            default ->
                throw new IOException(
                        "Unsupported constant pool tag: "
                        + tag
                );
        };
    }

    private static String className(
            List<CpEntry> pool,
            int classIndex)
            throws IOException {

        CpEntry entry =
                get(
                        pool,
                        classIndex
                );

        if (!(entry instanceof ClassEntry cls)) {

            throw new IOException(
                    "Expected CONSTANT_Class at index "
                    + classIndex
            );
        }

        return utf8(
                pool,
                cls.nameIndex
        );
    }

    private static NameAndTypeEntry nameAndType(
            List<CpEntry> pool,
            int index)
            throws IOException {

        CpEntry entry =
                get(
                        pool,
                        index
                );

        if (!(entry instanceof NameAndTypeEntry nat)) {

            throw new IOException(
                    "Expected CONSTANT_NameAndType at index "
                    + index
            );
        }

        return nat;
    }

    private static String utf8(
            List<CpEntry> pool,
            int index)
            throws IOException {

        CpEntry entry =
                get(
                        pool,
                        index
                );

        if (!(entry instanceof Utf8Entry utf)) {

            throw new IOException(
                    "Expected CONSTANT_Utf8 at index "
                    + index
            );
        }

        return utf.value;
    }

    private static CpEntry get(
            List<CpEntry> pool,
            int index)
            throws IOException {

        if (index <= 0
                || index >= pool.size()) {

            throw new IOException(
                    "Invalid constant pool index: "
                    + index
            );
        }

        CpEntry entry =
                pool.get(index);

        if (entry == null) {

            throw new IOException(
                    "Invalid constant pool entry: "
                    + index
            );
        }

        return entry;
    }

    private static int ensureUtf8(
            List<CpEntry> pool,
            String value) {

        for (int index = 1;
                index < pool.size();
                index++) {

            CpEntry entry =
                    pool.get(index);

            if (entry instanceof Utf8Entry utf
                    && utf.value.equals(value)) {

                return index;
            }
        }

        pool.add(
                new Utf8Entry(value)
        );

        return pool.size() - 1;
    }

    private static int ensureClass(
            List<CpEntry> pool,
            String className) {

        int utf8Index =
                ensureUtf8(
                        pool,
                        className
                );

        for (int index = 1;
                index < pool.size();
                index++) {

            CpEntry entry =
                    pool.get(index);

            if (entry instanceof ClassEntry cls
                    && cls.nameIndex
                    == utf8Index) {

                return index;
            }
        }

        pool.add(
                new ClassEntry(
                        utf8Index
                )
        );

        return pool.size() - 1;
    }

    private static int ensureNameAndType(
            List<CpEntry> pool,
            int nameIndex,
            int descriptorIndex) {

        for (int index = 1;
                index < pool.size();
                index++) {

            CpEntry entry =
                    pool.get(index);

            if (entry instanceof NameAndTypeEntry nat
                    && nat.nameIndex
                    == nameIndex
                    && nat.descriptorIndex
                    == descriptorIndex) {

                return index;
            }
        }

        pool.add(
                new NameAndTypeEntry(
                        nameIndex,
                        descriptorIndex
                )
        );

        return pool.size() - 1;
    }

    private abstract static class CpEntry {

        final int tag;

        CpEntry(int tag) {
            this.tag = tag;
        }

        final void write(
                DataOutputStream output)
                throws IOException {

            output.writeByte(tag);
            writeBody(output);
        }

        abstract void writeBody(
                DataOutputStream output)
                throws IOException;
    }

    private static final class Utf8Entry
            extends CpEntry {

        String value;

        Utf8Entry(String value) {
            super(1);
            this.value = value;
        }

        @Override
        void writeBody(
                DataOutputStream output)
                throws IOException {

            output.writeUTF(value);
        }
    }

    private static final class ClassEntry
            extends CpEntry {

        int nameIndex;

        ClassEntry(int nameIndex) {
            super(7);
            this.nameIndex = nameIndex;
        }

        @Override
        void writeBody(
                DataOutputStream output)
                throws IOException {

            output.writeShort(nameIndex);
        }
    }

    private static final class RefEntry
            extends CpEntry {

        int classIndex;
        int nameAndTypeIndex;

        RefEntry(
                int tag,
                int classIndex,
                int nameAndTypeIndex) {

            super(tag);

            this.classIndex =
                    classIndex;

            this.nameAndTypeIndex =
                    nameAndTypeIndex;
        }

        @Override
        void writeBody(
                DataOutputStream output)
                throws IOException {

            output.writeShort(classIndex);
            output.writeShort(
                    nameAndTypeIndex
            );
        }
    }

    private static final class NameAndTypeEntry
            extends CpEntry {

        int nameIndex;
        int descriptorIndex;

        NameAndTypeEntry(
                int nameIndex,
                int descriptorIndex) {

            super(12);

            this.nameIndex =
                    nameIndex;

            this.descriptorIndex =
                    descriptorIndex;
        }

        @Override
        void writeBody(
                DataOutputStream output)
                throws IOException {

            output.writeShort(nameIndex);
            output.writeShort(
                    descriptorIndex
            );
        }
    }

    private static final class RawEntry
            extends CpEntry {

        final byte[] data;

        RawEntry(
                int tag,
                byte[] data) {

            super(tag);
            this.data = data;
        }

        @Override
        void writeBody(
                DataOutputStream output)
                throws IOException {

            output.write(data);
        }
    }
}
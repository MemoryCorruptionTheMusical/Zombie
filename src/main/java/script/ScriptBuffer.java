package script;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

/** A bounded, script-owned buffer. Snapshots never share the writable storage. */
public final class ScriptBuffer {
    private final ByteArrayOutputStream data = new ByteArrayOutputStream();
    private void reserve(int n) {
        if (n > 65536 - data.size()) throw new IllegalArgumentException("Buffer exceeds 64 KiB");
    }
    public synchronized ScriptBuffer u8(int value) {
        if (value < 0 || value > 255) throw new IllegalArgumentException("Expected 0..255");
        reserve(1);
        data.write(value);
        return this;
    }
    public synchronized ScriptBuffer i32(int value) {
        reserve(4);
        for (int shift = 24; shift >= 0; shift -= 8) data.write(value >>> shift);
        return this;
    }
    public synchronized ScriptBuffer utf8(String value) {
        reserve(value.length());
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        reserve(bytes.length);
        data.writeBytes(bytes);
        return this;
    }
    public synchronized int size() { return data.size(); }
    public synchronized void clear() { data.reset(); }
    public synchronized Snapshot snapshot() { return new Snapshot(data.toByteArray()); }

    public static final class Snapshot {
        private final byte[] bytes;
        private Snapshot(byte[] bytes) { this.bytes = bytes; }
        public int size() { return bytes.length; }
        public int at(int i) { return Byte.toUnsignedInt(bytes[i]); }
        public String hex() { return HexFormat.ofDelimiter(" ").formatHex(bytes); }
        public byte[] bytes() { return bytes.clone(); }
    }
}

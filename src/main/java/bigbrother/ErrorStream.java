package bigbrother;

import java.io.*;
import java.nio.charset.Charset;
import java.util.regex.Pattern;

/** Forward stderr unchanged. Observe complete lines without feeding Swing listeners. */
final class ErrorStream extends OutputStream {
    private static final Pattern FAILURE = Pattern.compile(
            "(?:Exception in thread |ERROR:|[\\w.$]+(?:Exception|Error)(?::|$))");
    private final PrintStream original;
    private final Charset charset;
    private boolean reporting;
    private final ThreadLocal<ByteArrayOutputStream> lines = ThreadLocal.withInitial(ByteArrayOutputStream::new);

    private ErrorStream(PrintStream original) {
        this.original = original;
        charset = original.charset();
    }

    static void install() {
        var stream = new ErrorStream(System.err);
        System.setErr(new PrintStream(stream, true, stream.charset));
    }

    @Override public synchronized void write(int b) {
        original.write(b);
        if (!reporting) accept(lines.get(), b & 255);
    }

    @Override public synchronized void write(byte[] bytes, int offset, int length) {
        original.write(bytes, offset, length);
        if (!reporting) {
            var pending = lines.get();
            for (int i = offset; i < offset + length; i++) accept(pending, bytes[i] & 255);
        }
    }

    private void accept(ByteArrayOutputStream pending, int b) {
        if (b != '\n') pending.write(b);
        if (b != '\n' && pending.size() < 65536) return;
        String text = pending.toString(charset);
        pending.reset();
        if (text.endsWith("\r")) text = text.substring(0, text.length() - 1);
        if (text.isEmpty()) return;
        reporting = true;
        try {
            String trimmed = text.stripLeading();
            boolean continuation = trimmed.startsWith("at ") || trimmed.startsWith("... ")
                    || trimmed.startsWith("Caused by:") || trimmed.startsWith("Suppressed:");
            String level = "INFO";
            if (continuation) level = "TRACE";
            else if (trimmed.startsWith("WARNING:") || trimmed.startsWith("WARN:")) level = "WARN";
            else if (FAILURE.matcher(trimmed).lookingAt()) level = "ERROR";
            ExitTrace.consoleMessage(null, "stderr", level, text, true);
        } catch (RuntimeException ex) {
            original.println("BigBrother stderr capture failed: " + ex.getClass().getName());
        } finally { reporting = false; }
    }

    @Override public void flush() { original.flush(); }
}

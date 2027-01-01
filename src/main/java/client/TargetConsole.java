package client;

import bigbrother.ExitTrace;
import java.io.PrintStream;

/**
 * Stream choices belong to the defining target loader, independent of thread
 * context. This covers direct System accesses, not a sandbox or a JVM-wide hook.
 */
public final class TargetConsole {
    private final Port stdout = new Port();
    private final Port stderr = new Port();

    private static final class Port {
        private PrintStream host;
        private PrintStream view;
        private boolean redirected;
        private PrintStream local;

        synchronized PrintStream get(PrintStream current) {
            if (redirected) return local;
            if (current == null) return null;
            if (host != current) {
                host = current;
                // Closing this PrintStream must never close Zombie's console.
                view = new PrintStream(current, false, current.charset()) {
                    @Override public void close() { flush(); }
                };
            }
            return view;
        }

        synchronized void set(PrintStream stream) {
            redirected = stream != view || stream == null;
            local = redirected ? stream : null;
        }
    }

    private static TargetConsole of(Class<?> caller) {
        return TargetSystem.of(caller).console;
    }

    public static PrintStream out(Class<?> caller) { return of(caller).stdout.get(System.out); }
    public static PrintStream err(Class<?> caller) { return of(caller).stderr.get(System.err); }

    public static void setOut(PrintStream stream, Class<?> caller) {
        of(caller).stdout.set(stream);
        ExitTrace.activity("target-stream-set", caller.getClassLoader(), "stream", "stdout");
    }

    public static void setErr(PrintStream stream, Class<?> caller) {
        of(caller).stderr.set(stream);
        ExitTrace.activity("target-stream-set", caller.getClassLoader(), "stream", "stderr");
    }
}

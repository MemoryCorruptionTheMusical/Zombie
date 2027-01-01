package core.instrumentation;

import java.lang.instrument.Instrumentation;

/*
 * Holds the Instrumentation handle once the JVM has loaded this agent.
 * premain covers -javaagent. agentmain covers attaching after startup.
 */
public final class CorpseAgent {

    private static volatile Instrumentation instrumentation;

    // Only the instrumentation package needs the JVM handle.
    static Instrumentation instrumentation() {
        return instrumentation;
    }

    private static synchronized void register(Instrumentation agent) {
        if (instrumentation == null) instrumentation = java.util.Objects.requireNonNull(agent);
    }

    private CorpseAgent() {}

    public static void premain(String args, Instrumentation instrumentation) {
        register(instrumentation);
    }

    public static void agentmain(String args, Instrumentation instrumentation) {
        register(instrumentation);
    }
}

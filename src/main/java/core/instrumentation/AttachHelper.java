package core.instrumentation;

/*
 * Runs in its own JVM. This process is not allowed to attach to itself
 * unless jdk.attach.allowAttachSelf was set at startup, so AgentInstaller
 * launches this helper and lets it attach back to Zombie.
 *
 * args: pid, path to the agent jar
 */
public final class AttachHelper {

    private AttachHelper() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("pid and agent jar are required");
        }

        Class<?> virtualMachine = Class.forName("com.sun.tools.attach.VirtualMachine");
        Object machine = virtualMachine
            .getMethod("attach", String.class)
            .invoke(null, args[0]);

        try {
            virtualMachine
                .getMethod("loadAgent", String.class)
                .invoke(machine, args[1]);
        } finally {
            virtualMachine.getMethod("detach").invoke(machine);
        }
    }
}

package core.instrumentation;

import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.module.Configuration;
import java.lang.module.ModuleFinder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/*
 * Attaches a tiny agent to this JVM so loaded corpse classes can be
 * rewritten when a breakpoint is added or removed.
 *
 * The agent jar is built at runtime from CorpseAgent and AttachHelper.
 * Can-Retransform-Classes has to be true or retransformClasses is rejected.
 */
public final class AgentInstaller {

    public static volatile String agentError;
    private static boolean failed;

    private AgentInstaller() {}

    public static synchronized boolean tryInstall() {
        if (CorpseAgent.instrumentation() != null) {
            return true;
        }

        if (failed) {
            return false;
        }

        try {
            System.setProperty("jdk.attach.allowAttachSelf", "true");
            Path jar = agentJar();
            String pid = String.valueOf(ProcessHandle.current().pid());

            try {
                Object machine = attach(pid);

                try {
                    machine.getClass()
                        .getMethod("loadAgent", String.class)
                        .invoke(machine, jar.toAbsolutePath().toString());
                } finally {
                    machine.getClass().getMethod("detach").invoke(machine);
                }
            } catch (Throwable selfAttachFailed) {
                // HotSpot only honors jdk.attach.allowAttachSelf when it was
                // set at startup. A helper process can still attach to us.
                attachFromHelper(pid, jar, selfAttachFailed);
            }

            if (CorpseAgent.instrumentation() == null) {
                throw new IllegalStateException(
                    "The agent loaded without providing Instrumentation"
                );
            }

            agentError = null;
            return true;

        } catch (Throwable ex) {
            failed = true;
            agentError = root(ex).toString();
            return false;
        }
    }


    private static Object attach(String pid) throws Exception {
        Class<?> virtualMachine = virtualMachineClass();
        return virtualMachine.getMethod("attach", String.class).invoke(null, pid);
    }

    private static Class<?> virtualMachineClass() throws Exception {
        try {
            return Class.forName("com.sun.tools.attach.VirtualMachine");
        } catch (ClassNotFoundException missing) {
            ModuleFinder finder = ModuleFinder.ofSystem();

            if (finder.find("jdk.attach").isEmpty()) {
                throw missing;
            }

            Configuration configuration = ModuleLayer.boot()
                .configuration()
                .resolveAndBind(
                finder,
                ModuleFinder.of(),
                Set.of("jdk.attach")
            );

            ModuleLayer layer = ModuleLayer.boot().defineModulesWithOneLoader(
                configuration,
                ClassLoader.getSystemClassLoader()
            );

            return Class.forName(
                "com.sun.tools.attach.VirtualMachine",
                true,
                layer.findLoader("jdk.attach")
            );
        }
    }

    private static Path agentJar() throws Exception {
        Path jar = Files.createTempFile("zombie-corpse-agent", ".jar");
        Manifest manifest = new Manifest();
        Attributes attributes = manifest.getMainAttributes();
        attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
        attributes.put(
            new Attributes.Name("Agent-Class"),
            CorpseAgent.class.getName()
        );

        attributes.put(
            new Attributes.Name("Premain-Class"),
            CorpseAgent.class.getName()
        );

        attributes.put(
            Attributes.Name.MAIN_CLASS,
            AttachHelper.class.getName()
        );
        attributes.put(new Attributes.Name("Can-Redefine-Classes"), "true");
        attributes.put(new Attributes.Name("Can-Retransform-Classes"), "true");

        try (JarOutputStream output = new JarOutputStream(
            new FileOutputStream(jar.toFile()),
            manifest
        )) {
            writeClass(output, CorpseAgent.class);
            writeClass(output, AttachHelper.class);
        }

        return jar;
    }

    private static void writeClass(JarOutputStream output, Class<?> type) throws Exception {
        String entry = type.getName().replace('.', '/') + ".class";

        try (InputStream classFile = type.getResourceAsStream(type.getSimpleName() + ".class")) {
            if (classFile == null) {
                throw new IllegalStateException(entry + " is missing");
            }

            output.putNextEntry(new JarEntry(entry));
            output.write(classFile.readAllBytes());
            output.closeEntry();
        }
    }

    private static void attachFromHelper(String pid, Path jar, Throwable selfAttachFailed) throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");

        if (!Files.exists(java)) {
            java = Path.of(System.getProperty("java.home"), "bin", "java");
        }

        Process process = new ProcessBuilder(
            java.toString(),
            "--add-modules",
            "jdk.attach",
            "-jar",
            jar.toAbsolutePath().toString(),
            pid,
            jar.toAbsolutePath().toString()
        ).redirectErrorStream(true).start();

        byte[] output = process.getInputStream().readAllBytes();
        boolean finished = process.waitFor(30, TimeUnit.SECONDS);

        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("Timed out attaching to the corpse");
        }

        if (process.exitValue() != 0 || CorpseAgent.instrumentation() == null) {
            String text = new String(output).trim();
            String detail = text.isEmpty() ? root(selfAttachFailed).getMessage() : text;
            throw new IllegalStateException("Could not attach to this JVM. " + detail);
        }
    }

    private static Throwable root(Throwable ex) {
        while (ex.getCause() != null && ex.getCause() != ex) {
            ex = ex.getCause();
        }

        return ex;
    }
}

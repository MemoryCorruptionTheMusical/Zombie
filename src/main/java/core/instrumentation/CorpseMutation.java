package core.instrumentation;

import client.CorpseClassTransformer;
import client.CorpseTransformers;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;

/**
 * Runtime mutation plumbing for corpse classes.
 *
 * CorpseTransformers owns the transformation chain.
 *
 * CorpseClassLoader applies that chain directly when Instrumentation is not
 * available. When Instrumentation is available, this class bridges the same
 * transformation chain into the JVM so it applies both during class definition
 * and during retransformation of already-loaded classes.
 *
 * Core knows how to make a corpse mutable.
 * It does not know why anybody wants to mutate it.
 */
public final class CorpseMutation {

    private static volatile boolean transformerInstalled;

    private static final ClassFileTransformer JVM_TRANSFORMER =
            new ClassFileTransformer() {

                @Override
                public byte[] transform(
                        ClassLoader loader,
                        String className,
                        Class<?> classBeingRedefined,
                        ProtectionDomain protectionDomain,
                        byte[] classfileBuffer) {

                    if (loader == null
                            || className == null
                            || classfileBuffer == null) {

                        return null;
                    }

                    try {
                        byte[] transformed =
                                CorpseTransformers.transform(
                                        loader,
                                        className,
                                        classfileBuffer
                                );

                        /*
                         * Returning null means unchanged to Instrumentation.
                         *
                         * CorpseTransformers returns the original array when
                         * nobody changed anything.
                         */
                        if (transformed == classfileBuffer) {
                            return null;
                        }

                        return transformed;

                    } catch (Throwable ex) {

                        /*
                         * One bad transformation should not prevent the JVM
                         * from defining/retransforming the original class.
                         *
                         * The feature that supplied the transformer owns the
                         * consequences of its transformation.
                         */
                        ex.printStackTrace();
                        return null;
                    }
                }
            };

    private CorpseMutation() {
    }

    /**
     * Registers a transformation for one corpse class loader.
     *
     * Registration affects future class definitions and future
     * retransformation requests.
     *
     * It does not automatically retransform every already-loaded class.
     */
    public static void register(
            ClassLoader loader,
            CorpseClassTransformer transformer) {

        CorpseTransformers.register(
                loader,
                transformer
        );

        ensureJvmTransformer();
    }

    public static void unregister(
            ClassLoader loader,
            CorpseClassTransformer transformer) {

        CorpseTransformers.unregister(
                loader,
                transformer
        );
    }

    /**
     * Retransforms one already-loaded class in a corpse.
     *
     * The JVM supplies the original class definition bytes to our transformer,
     * and the complete current CorpseTransformers chain is reapplied.
     */
    public static void retransform(
            ClassLoader loader,
            String className)
            throws Exception {

        Instrumentation instrumentation =
                CorpseAgent.instrumentation();

        if (instrumentation == null) {
            throw new IllegalStateException(
                    "JVM Instrumentation is not available."
                            + (AgentInstaller.agentError == null
                            ? ""
                            : " " + AgentInstaller.agentError)
            );
        }

        ensureJvmTransformer();

        Class<?> type =
                loadedClass(
                        loader,
                        className
                );

        if (type == null) {
            return;
        }

        if (!instrumentation.isModifiableClass(type)) {
            throw new IllegalStateException(
                    className
                            + " is loaded but the JVM does not consider it modifiable"
            );
        }

        instrumentation.retransformClasses(type);
    }

    /**
     * Returns the loaded Class for this exact corpse loader, or null.
     */
    public static Class<?> loadedClass(
            ClassLoader loader,
            String className) {

        Instrumentation instrumentation =
                CorpseAgent.instrumentation();

        if (instrumentation == null) {
            return null;
        }

        String dot =
                className.replace('/', '.');

        for (Class<?> type :
                instrumentation.getAllLoadedClasses()) {

            if (type.getClassLoader() == loader
                    && dot.equals(type.getName())) {

                return type;
            }
        }

        return null;
    }

    /** Snapshot of classes defined by this loader. Does not initiate class loading. */
    public static java.util.List<Class<?>> loadedClasses(ClassLoader loader) {
        var agent = CorpseAgent.instrumentation();
        if (agent == null) throw new IllegalStateException("JVM Instrumentation is not available");
        var result = new java.util.ArrayList<Class<?>>();
        for (Class<?> type : agent.getAllLoadedClasses()) {
            if (type.getClassLoader() == loader) result.add(type);
        }
        return java.util.List.copyOf(result);
    }

    public static boolean available() {
        return CorpseAgent.instrumentation() != null;
    }

    public static synchronized void ensureJvmTransformer() {

        if (transformerInstalled) {
            return;
        }

        Instrumentation instrumentation =
                CorpseAgent.instrumentation();

        if (instrumentation == null) {
            return;
        }

        instrumentation.addTransformer(
                JVM_TRANSFORMER,
                true
        );

        transformerInstalled = true;
    }
}
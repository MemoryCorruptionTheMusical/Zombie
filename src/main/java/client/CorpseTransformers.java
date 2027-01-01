package client;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Registry for transformations applied by CorpseClassLoader immediately
 * before a corpse class is defined.
 *
 * This is Core plumbing. It provides the mechanism for transforming corpse
 * bytecode without knowing what any transformation is for.
 */
public final class CorpseTransformers {

    private static final Map<
            ClassLoader,
            CopyOnWriteArrayList<CorpseClassTransformer>>
            transformers = new ConcurrentHashMap<>();

    private CorpseTransformers() {
    }

    public static void register(
            ClassLoader loader,
            CorpseClassTransformer transformer) {

        if (loader == null) {
            throw new IllegalArgumentException(
                    "Corpse class loader cannot be null"
            );
        }

        if (transformer == null) {
            throw new IllegalArgumentException(
                    "Corpse class transformer cannot be null"
            );
        }

        transformers
                .computeIfAbsent(
                        loader,
                        ignored ->
                                new CopyOnWriteArrayList<>()
                )
                .addIfAbsent(transformer);
    }

    public static void unregister(
            ClassLoader loader,
            CorpseClassTransformer transformer) {

        if (loader == null || transformer == null) {
            return;
        }

        List<CorpseClassTransformer> list =
                transformers.get(loader);

        if (list == null) {
            return;
        }

        list.remove(transformer);

        if (list.isEmpty()) {
            transformers.remove(loader, list);
        }
    }

    public static byte[] transform(
            ClassLoader loader,
            String className,
            byte[] original)
            throws Exception {

        List<CorpseClassTransformer> list =
                transformers.get(loader);

        if (list == null) list = List.of();

        byte[] current = original;

        for (CorpseClassTransformer transformer : list) {

            try {
                // A failing transformer may have modified its input before throwing.
                byte[] input = current.clone();
                byte[] transformed = transformer.transform(loader, className, input);
                if (transformed == null) continue;
                // An explicitly returned new array is a transformation even when bytes match.
                if (transformed == input && java.util.Arrays.equals(current, input)) continue;
                bigbrother.ExitTrace.transformed(loader, className, transformer, current.length, transformed.length);
                current = transformed;
            } catch (VirtualMachineError fatal) {
                throw fatal;
            } catch (Throwable failure) {
                System.err.println("Skipping " + transformer.getClass().getName() + " for " + className);
                failure.printStackTrace();
            }
        }

        // Last pass also covers global accesses introduced by earlier transformers.
        if (loader instanceof CorpseClassLoader corpse) {
            try {
                return TargetSystem.rewrite(current, corpse.targetSystem().trackingResources());
            } catch (RuntimeException | LinkageError failure) {
                System.err.println("Target isolation unavailable for " + className + ": " + failure);
            }
        }
        return current;
    }
}
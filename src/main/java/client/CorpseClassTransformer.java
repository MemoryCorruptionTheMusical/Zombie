package client;

/**
 * Generic transformation hook for corpse classes before they are defined.
 *
 * Core knows that Blocks and other extensions may want to transform class
 * bytes. Core does not know why they are being transformed.
 *
 * Returning null means "leave the supplied bytes unchanged".
 */
@FunctionalInterface
public interface CorpseClassTransformer {

    byte[] transform(
            ClassLoader loader,
            String className,
            byte[] classBytes)
            throws Exception;
}
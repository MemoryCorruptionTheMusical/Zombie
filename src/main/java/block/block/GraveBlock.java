package block.block;

/**
 * Early-loading Zombie extension.
 *
 * Graves are trusted in-process code. This class provides a lifecycle hook,
 * not a capability boundary. A Grave executes with the same effective
 * permissions as Zombie Core.
 */
public abstract class GraveBlock {

    public abstract void awaken()
            throws Exception;
}
package cn.kycraft.lattice.core.vfs;

/**
 * A closeable registration for a watched prefix, mounted backend, or polled filesystem. Closing the handle detaches its own registration. The operation is idempotent.
 */
public interface VfsSubscription extends AutoCloseable {
    /**
     * Detaches this registration. For a mount handle this unmounts the associated backend using its configured ownership policy.
     */
    @Override
    void close();

    /**
     * Tests whether the registration is no longer active.
     *
     * @return whether the handle’s registration has closed or been detached
     */
    boolean isClosed();

    /**
     * Identifies the path covered by this registration. A whole-filesystem polling registration uses the root; a mount handle uses its mount point.
     *
     * @return the registered virtual path
     */
    VfsPath watchedPrefix();
}

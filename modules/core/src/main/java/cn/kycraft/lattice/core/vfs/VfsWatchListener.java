package cn.kycraft.lattice.core.vfs;

/**
 * Receives a change batch when at least one entry matches the watched prefix. The standard dispatcher passes the original batch, including any entries outside that prefix.
 */
@FunctionalInterface
public interface VfsWatchListener {
    /**
     * Handles one matching change notification. The standard dispatcher invokes this callback on the thread publishing the event.
     *
     * @param event the complete change batch for this notification
     */
    void onChange(VfsChangeEvent event);
}

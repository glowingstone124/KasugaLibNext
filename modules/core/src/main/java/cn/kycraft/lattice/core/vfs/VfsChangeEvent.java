package cn.kycraft.lattice.core.vfs;

import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A batch of changes from one virtual-filesystem source. A watched prefix matches either the current path or the previous path of any entry.
 *
 * @param sourceId identifier supplied by the source reporting the changes
 * @param origin source of the change notification
 * @param generation sequence number supplied by the producer; the standard dispatcher increments its own sequence per nonempty batch, while a mount table’s combined poll result uses zero
 * @param timestampMillis producer-supplied event time in milliseconds since the Unix epoch
 * @param changes ordered entries retained as an unmodifiable snapshot
 */
public record VfsChangeEvent(
        String sourceId,
        ChangeOrigin origin,
        long generation,
        long timestampMillis,
        List<EntryChange> changes
) {
    /**
     * Creates an event with a shallow, ordered snapshot of the supplied list. The other components are stored as supplied.
     *
     * @param sourceId identifier of the reporting source
     * @param origin origin of the notification
     * @param generation sequence value supplied by the producer
     * @param timestampMillis event time, in milliseconds since the Unix epoch
     * @param changes entries to snapshot in their supplied order
     * @throws NullPointerException if the list or any entry in it is null
     */
    public VfsChangeEvent {
        changes = List.copyOf(changes);
    }

    /**
     * Tests both sides of a move against the prefix. The root matches every nonempty batch; the exact path and its descendants match a non-root prefix.
     *
     * @param prefix watched path to test
     * @return whether at least one entry has a current or previous path under the prefix
     */
    public boolean affects(VfsPath prefix) {
        if (prefix.isRoot()) {
            return !changes.isEmpty();
        }
        for (EntryChange change : changes) {
            if (change.path().startsWith(prefix)
                    || (change.previousPath() != null && change.previousPath().startsWith(prefix))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Classifies the operation on an entry reported by a virtual filesystem.
     */
    public enum ChangeKind {
        /** A file or directory appeared at the recorded path. */
        CREATED,
        /** An existing entry changed at the recorded path. */
        MODIFIED,
        /** An entry was removed from the recorded path. */
        DELETED,
        /** An entry changed location; the destination is the current path. */
        MOVED,
        /** A producer-defined aggregate entry. An event can also carry multiple individually classified entries. */
        BATCH
    }

    /**
     * Identifies whether the VFS initiated an operation or detected an outside edit.
     */
    public enum ChangeOrigin {
        /** A change made through a virtual filesystem’s own mutation operations. */
        INTERNAL_WRITE,
        /** A disk-side change detected by a backend when it polls for updates. */
        EXTERNAL_DISK
    }

    /**
     * Describes one affected entry. For moves, the destination and source allow listeners watching different prefixes to respond to the same event.
     *
     * @param kind kind of change recorded by the producer
     * @param path affected path, or the destination for a move
     * @param previousPath prior path when supplied, such as the source of a move
     * @param stat producer-supplied node state, or null if no state accompanies the entry
     */
    public record EntryChange(
            ChangeKind kind,
            VfsPath path,
            @Nullable VfsPath previousPath,
            @Nullable VfsNodeStat stat
    ) {
    }
}

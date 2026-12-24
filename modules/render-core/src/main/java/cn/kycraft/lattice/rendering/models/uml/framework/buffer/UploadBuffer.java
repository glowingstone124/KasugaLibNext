package cn.kycraft.lattice.rendering.models.uml.framework.buffer;

import java.nio.ByteBuffer;
import java.util.BitSet;

/**
 * Render-thread snapshot storage with in-flight reuse protection. Uploads take a
 * complete direct snapshot, preserving its position/limit. Dirty bits identify
 * elements, stride counts bytes, mergeGap counts elements; null dirty bits or
 * force request a full refresh. Empty dirty bits may reuse unchanged storage.
 * The returned integer is an opaque device handle. Every consumer/replay must
 * call markSubmitted before another upload can replace its snapshot. Busy slots
 * must not be overwritten; implementations may orphan storage without waiting.
 * close is idempotent and retires all storage and fences.
 */
public interface UploadBuffer extends AutoCloseable {
    /**
     * Returns the active device buffer handle.
     *
     * @return current handle, or zero before the first published upload and after close
     */
    int bufferId();
    /**
     * Returns the active slot’s allocated storage capacity.
     *
     * @return capacity in bytes, or zero when no slot is active
     */
    int capacityBytes();
    /**
     * Uploads the remaining bytes of a complete direct snapshot as a full refresh while preserving the caller’s position and limit.
     *
     * @param snapshot direct buffer containing the entire new snapshot
     * @return handle of the published device storage
     */
    int upload(ByteBuffer snapshot);
    /**
     * Publishes the full snapshot or catches up a reusable slot from its own last-seen version. A length or stride change, a null mask or a forced refresh selects the full data. An empty dirty mask can retain the current slot.
     *
     * @param snapshot complete direct snapshot, including unchanged elements
     * @param dirty changed element indices, or {@code null} for a full upload
     * @param elementStride number of bytes per element; must divide the remaining snapshot length
     * @param mergeGap maximum unchanged gap, measured in elements, that may be written together
     * @param force whether to refresh the complete snapshot
     * @return active device buffer handle
     */
    int upload(ByteBuffer snapshot, BitSet dirty, int elementStride, int mergeGap, boolean force);
    /**
     * Marks the currently published snapshot as consumed. Call after every submission that reads it, including repeat draws before the next upload.
     */
    void markSubmitted();
}

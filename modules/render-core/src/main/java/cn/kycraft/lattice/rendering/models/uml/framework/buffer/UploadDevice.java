package cn.kycraft.lattice.rendering.models.uml.framework.buffer;

import java.nio.ByteBuffer;
import java.util.BitSet;

/**
 * Device operations used by upload rings. Handles are opaque; zero means absent.
 * ready must poll without waiting. allocate replaces storage while queued reads
 * retain the old allocation; write updates only the requested element ranges.
 * Upload operations preserve the caller's snapshot position and limit. The ring
 * owns handles/fences; the device owns host API calls and binding restoration.
 */
public interface UploadDevice {
    /**
     * Selects whether every changed upload should replace storage by a full device-managed write instead of polling ring fences.
     *
     * @return {@code true} to use {@link #uploadOrphaned}; the default is {@code false}
     */
    default boolean orphanEveryUpload() { return false; }
    /**
     * Describes the device’s upload strategy for diagnostics.
     *
     * @return strategy label; the default is {@code common-fenced-mapping}
     */
    default String strategy() { return "common-fenced-mapping"; }
    /**
     * Replaces storage and uploads the entire snapshot when {@link #orphanEveryUpload()} selects that policy.
     *
     * @param buffer existing device buffer handle
     * @param snapshot complete direct snapshot at its current position and limit
     * @throws UnsupportedOperationException when using the default implementation
     */
    default void uploadOrphaned(int buffer, ByteBuffer snapshot) { throw new UnsupportedOperationException(); }
    /**
     * Creates a buffer handle for use in a ring slot.
     *
     * @return new device handle, or zero when creation fails
     */
    int createBuffer();
    /**
     * Releases an owned device buffer handle.
     *
     * @param buffer handle returned by {@link #createBuffer()}
     */
    void deleteBuffer(int buffer);
    /**
     * Inserts a completion marker behind the previously submitted consumers.
     *
     * @return completion handle, or zero when the marker could not be created
     */
    long fence();
    /**
     * Polls a live fence without waiting for the work to finish.
     *
     * @param fence completion handle to poll
     * @return whether the previously submitted work has completed
     */
    boolean ready(long fence);
    /**
     * Retires a completion handle while previously submitted work retains its device-side lifetime.
     *
     * @param fence completion handle to release
     */
    void deleteFence(long fence);
    /**
     * Allocates replacement storage for an existing handle; earlier queued consumers retain the old storage.
     *
     * @param buffer existing device buffer handle
     * @param bytes size of the new storage in bytes
     */
    void allocate(int buffer, int bytes);
    /**
     * Copies the selected element spans from the complete snapshot, optionally bridging small gaps. Offsets are relative to the snapshot’s position.
     *
     * @param buffer destination device buffer
     * @param snapshot complete direct source snapshot
     * @param elements changed element indices
     * @param stride bytes per element
     * @param mergeGap maximum number of clean elements that may be bridged
     */
    void write(int buffer, ByteBuffer snapshot, BitSet elements, int stride, int mergeGap);
}

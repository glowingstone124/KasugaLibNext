package cn.kycraft.lattice.rendering.models.uml.backend.gpu;

import cn.kycraft.lattice.rendering.models.uml.framework.buffer.UploadBuffer;
import cn.kycraft.lattice.rendering.models.uml.framework.buffer.UploadDevice;
import cn.kycraft.lattice.rendering.models.uml.framework.buffer.UploadRing;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL31;
import org.lwjgl.opengl.GL32;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.util.BitSet;

/**
 * OpenGL adapter for the backend-independent upload ring. Keeps the historic
 * constructors, stats and native FloatBuffer view available to existing callers.
 */
public final class GpuUploadRing implements UploadBuffer {
    /**
     * OpenGL-facing name for the buffer and fence operations accepted by the shared ring.
     */
    public interface Device extends UploadDevice {}

    /**
     * Counts completed ring operations since construction. Read these together to distinguish replacement caused by busy storage from a device’s unconditional orphaning policy.
     *
     * @param uploads successful upload operations, excluding unchanged fast-path returns
     * @param bytesUploaded logical byte spans written, including bridged gaps between dirty ranges
     * @param storageAllocations storage replacements, including policy-driven orphan uploads
     * @param busyOrphans replacements because every ring slot was still busy
     * @param fencePolls polls of existing fences while selecting a reusable slot
     * @param fencesCreated successful submissions of completion fences
     * @param policyOrphans replacements required by the device’s orphan-every-upload strategy
     */
    public record Stats(long uploads, long bytesUploaded, long storageAllocations,
                        long busyOrphans, long fencePolls, long fencesCreated, long policyOrphans) {}

    private final UploadRing ring;

    /**
     * Creates a three-slot ring backed by the OpenGL device adapter.
     */
    public GpuUploadRing() { this(3, new GlDevice()); }

    /**
     * Creates an adapter for a supplied device, with lazily allocated slot storage.
     *
     * @param capacity number of ring slots, at least one
     * @param device device implementing the upload operations
     * @throws IllegalArgumentException if capacity is below one
     * @throws NullPointerException if the device is null
     */
    public GpuUploadRing(int capacity, UploadDevice device) {
        ring = new UploadRing(capacity, device);
    }

    /**
     * Returns the active device buffer handle.
     *
     * @return current handle, or zero before the first published upload and after close
     */
    @Override public int bufferId() { return ring.bufferId(); }
    /**
     * Returns the active slot’s allocated storage capacity.
     *
     * @return capacity in bytes, or zero when no slot is active
     */
    @Override public int capacityBytes() { return ring.capacityBytes(); }
    /**
     * Returns the upload policy label reported by the device.
     *
     * @return device strategy name
     */
    public String strategy() { return ring.strategy(); }
    /**
     * Captures this adapter’s view of the underlying ring counters.
     *
     * @return immutable statistics snapshot
     */
    public Stats stats() {
        UploadRing.Stats stats = ring.stats();
        return new Stats(stats.uploads(), stats.bytesUploaded(), stats.storageAllocations(),
                stats.busyOrphans(), stats.fencePolls(), stats.fencesCreated(), stats.policyOrphans());
    }

    /**
     * Uploads the remaining bytes of a complete direct snapshot as a full refresh while preserving the caller’s position and limit.
     *
     * @param snapshot direct buffer containing the entire new snapshot
     * @return handle of the published device storage
     */
    @Override public int upload(ByteBuffer snapshot) { return ring.upload(snapshot); }

    /**
     * Uploads a byte view of the remaining direct floats as a complete snapshot, starting at the current float position.
     *
     * @param snapshot direct buffer of native float data
     * @return active device buffer handle
     * @throws IllegalArgumentException if the float buffer is not direct
     * @throws ArithmeticException if the remaining byte count exceeds a signed integer
     */
    public int upload(FloatBuffer snapshot) {
        if (!snapshot.isDirect()) throw new IllegalArgumentException("Direct snapshot required");
        return upload(MemoryUtil.memByteBuffer(MemoryUtil.memAddress(snapshot),
                Math.multiplyExact(snapshot.remaining(), Float.BYTES)));
    }

    /**
     * Publishes the full snapshot or catches up a reusable slot from its own last-seen version. A length or stride change, a null mask or a forced refresh selects the full data. An empty dirty mask can retain the current slot.
     *
     * @param snapshot complete direct snapshot, including unchanged elements
     * @param dirty changed element indices, or {@code null} for a full upload
     * @param stride number of bytes per element; must divide the remaining snapshot length
     * @param mergeGap maximum unchanged gap, measured in elements, that may be written together
     * @param force whether to refresh the complete snapshot
     * @return active device buffer handle
     * @throws IllegalArgumentException if the snapshot is not direct, the layout is invalid or a dirty index is out of bounds
     * @throws IllegalStateException if the ring is closed or the required device handle cannot be created
     */
    @Override public int upload(ByteBuffer snapshot, BitSet dirty, int stride, int mergeGap, boolean force) {
        return ring.upload(snapshot, dirty, stride, mergeGap, force);
    }

    /**
     * Marks the current slot as read by a submitted consumer. Call after each draw or replay using that snapshot. A fenced ring coalesces repeat uses until the slot is about to be replaced.
     *
     * @throws IllegalStateException if the ring is closed
     */
    @Override public void markSubmitted() { ring.markSubmitted(); }
    /**
     * Releases the ring’s completion fences and buffers. Repeated calls leave the ring closed.
     */
    @Override public void close() { ring.close(); }

    /** COPY_WRITE avoids VAO changes and Minecraft's cached ARRAY_BUFFER binding. */
    public static class GlDevice implements Device {
        /**
         * Generates an OpenGL buffer name in the current context.
         *
         * @return generated buffer name
         */
        @Override public int createBuffer() { return GL15.glGenBuffers(); }
        /**
         * Deletes the OpenGL buffer name owned by the ring.
         *
         * @param buffer OpenGL buffer name
         */
        @Override public void deleteBuffer(int buffer) { GL15.glDeleteBuffers(buffer); }
        /**
         * Places an OpenGL sync object after previously submitted commands.
         *
         * @return sync handle from {@code glFenceSync}, or zero on failure
         */
        @Override public long fence() { return GL32.glFenceSync(GL32.GL_SYNC_GPU_COMMANDS_COMPLETE, 0); }
        /**
         * Checks an OpenGL sync object with zero timeout.
         *
         * @param fence sync handle to poll
         * @return whether the fence was already signalled or became satisfied
         * @throws IllegalStateException if the OpenGL wait reports failure
         */
        @Override public boolean ready(long fence) {
            int result = GL32.glClientWaitSync(fence, 0, 0L);
            if (result == GL32.GL_WAIT_FAILED) throw new IllegalStateException("Upload fence poll failed");
            return result == GL32.GL_ALREADY_SIGNALED || result == GL32.GL_CONDITION_SATISFIED;
        }
        /**
         * Deletes a sync object previously obtained from {@link #fence()}.
         *
         * @param fence OpenGL sync handle
         */
        @Override public void deleteFence(long fence) { GL32.glDeleteSync(fence); }
        /**
         * Replaces the buffer’s streaming storage through the copy-write target, then restores its prior binding.
         *
         * @param buffer OpenGL buffer name
         * @param bytes requested storage size
         */
        @Override public void allocate(int buffer, int bytes) {
            int previous = GL11.glGetInteger(GL31.GL_COPY_WRITE_BUFFER);
            try {
                GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, buffer);
                GL15.glBufferData(GL31.GL_COPY_WRITE_BUFFER, bytes, GL15.GL_STREAM_DRAW);
            } finally { GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, previous); }
        }
        /**
         * Maps the span from the first selected element through the last, copying merged ranges from the snapshot. The previous copy-write binding is restored. An empty mask leaves storage untouched.
         *
         * @param buffer destination OpenGL buffer name
         * @param snapshot complete direct source snapshot
         * @param elements changed element indices
         * @param stride bytes per element
         * @param gap maximum clean gap in elements to copy with adjacent ranges
         * @throws IllegalStateException if mapping fails or unmapping reports lost contents
         */
        @Override public void write(int buffer, ByteBuffer snapshot, BitSet elements, int stride, int gap) {
            if (elements.isEmpty()) return;
            int previous = GL11.glGetInteger(GL31.GL_COPY_WRITE_BUFFER);
            try {
                GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, buffer);
                int first = elements.nextSetBit(0) * stride;
                int length = elements.length() * stride - first;
                // The ring has already retired or orphaned this store. Let the
                // CPU write it without a second, implicit driver synchronization.
                ByteBuffer mapped = GL30.glMapBufferRange(GL31.GL_COPY_WRITE_BUFFER, first, length,
                        GL30.GL_MAP_WRITE_BIT | GL30.GL_MAP_UNSYNCHRONIZED_BIT);
                if (mapped == null) throw new IllegalStateException("Cannot map upload buffer");
                try {
                    for (int start = elements.nextSetBit(0); start >= 0;) {
                        int end = elements.nextClearBit(start), next = elements.nextSetBit(end);
                        while (next >= 0 && next - end <= gap) { end = elements.nextClearBit(next); next = elements.nextSetBit(end); }
                        MemoryUtil.memCopy(MemoryUtil.memAddress(snapshot) + (long) start * stride,
                                MemoryUtil.memAddress(mapped) + (long) start * stride - first, (long) (end - start) * stride);
                        start = next;
                    }
                } finally {
                    if (!GL15.glUnmapBuffer(GL31.GL_COPY_WRITE_BUFFER))
                        throw new IllegalStateException("Upload buffer contents lost while unmapping");
                }
            } finally { GL15.glBindBuffer(GL31.GL_COPY_WRITE_BUFFER, previous); }
        }
    }
}

package cn.kycraft.lattice.rendering.buffer;

import cn.kycraft.lattice.Lattice;
import com.mojang.blaze3d.systems.RenderSystem;
import it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;
import org.jetbrains.annotations.ApiStatus;

/**
 * Spreads the GPU cost of replacing large groups of Minecraft terrain buffers over subsequent frames.
 * The wrapper objects become invalid immediately, so late uploads still see a closed buffer.
 */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class VertexBufferRetirement {
    private static final int MAX_PENDING = 262_144;
    private static final long FRAME_NANOS = 750_000;
    private static final IntArrayFIFOQueue arrays = new IntArrayFIFOQueue();
    private static final IntArrayFIFOQueue buffers = new IntArrayFIFOQueue();
    private static boolean collecting;
    private static TerrainSectionUse buildingSections;

    private VertexBufferRetirement() {}

    /**
     * Runs the supplied operation now on the render thread. Calls to VertexBuffer.close() within it
     * invalidate their handles normally and transfer deletion of the GL names to the frame queue.
     * The queue keeps at most 262,144 names. Excess names are deleted synchronously.
     * A vanilla ViewArea built in this scope allocates its terrain GL names on first use.
     * Section workers still receive valid Java buffers and uploads stay on the render thread.
     * The operation can nest and its exceptions propagate after the scope is restored.
     */
    public static void spread(Runnable operation) {
        RenderSystem.assertOnRenderThread();
        boolean previous = collecting;
        collecting = true;
        try {
            operation.run();
        } finally {
            collecting = previous;
        }
    }

    /** Internal hook delimiting the synchronous construction of a terrain section grid. */
    @ApiStatus.Internal
    public static void buildSections(TerrainSectionUse use, Runnable operation) {
        TerrainSectionUse previous = buildingSections;
        buildingSections = use;
        try {
            operation.run();
        } finally {
            buildingSections = previous;
        }
    }

    /** Internal constructor hook. Only new terrain buffers in a render-thread replacement opt in. */
    @ApiStatus.Internal
    public static boolean allocateOnUse() {
        return collecting && buildingSections != null;
    }

    /** Internal render-thread hook. A regular eager grid also fences late compilation results. */
    @ApiStatus.Internal
    public static TerrainSectionUse currentGrid() {
        return buildingSections;
    }

    /** Returns the number of GL buffer and array names awaiting deletion on the render thread. */
    public static int pending() {
        RenderSystem.assertOnRenderThread();
        return arrays.size() + buffers.size();
    }

    /** Internal hook for VertexBuffer.close(). A true result transfers ownership to the queue. */
    @ApiStatus.Internal
    public static boolean enqueue(int name, boolean array) {
        if (!collecting || !RenderSystem.isOnRenderThread() || pending() >= MAX_PENDING) return false;
        (array ? arrays : buffers).enqueue(name);
        return true;
    }

    private static void drain(int count) {
        // A VAO can keep a buffer alive after its name is released. Detach those references first.
        while (count > 0 && !arrays.isEmpty()) {
            RenderSystem.glDeleteVertexArrays(arrays.dequeueInt());
            count--;
        }
        while (count-- > 0 && !buffers.isEmpty()) RenderSystem.glDeleteBuffers(buffers.dequeueInt());
    }

    @SubscribeEvent
    static void endFrame(RenderFrameEvent.Post event) {
        if (arrays.isEmpty() && buffers.isEmpty()) return;
        long start = System.nanoTime();
        do {
            drain(128);
        } while ((!arrays.isEmpty() || !buffers.isEmpty()) && System.nanoTime() - start < FRAME_NANOS);
    }

    @SubscribeEvent
    static void shutdown(GameShuttingDownEvent event) {
        if (RenderSystem.isOnRenderThread()) drain(pending());
    }
}

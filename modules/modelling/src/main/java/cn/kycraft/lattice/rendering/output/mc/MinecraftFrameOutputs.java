package cn.kycraft.lattice.rendering.output.mc;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.rendering.output.FrameBlitter;
import cn.kycraft.lattice.rendering.output.FrameOutputMode;
import cn.kycraft.lattice.rendering.output.FrameOutputRouter;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.output.OutputFrame;
import cn.kycraft.lattice.rendering.output.gl.FramebufferScope;
import cn.kycraft.lattice.rendering.output.gl.OutputFramebuffer;
import org.lwjgl.opengl.GL30;

import java.util.function.Consumer;

/** Final, post-GUI Minecraft output. No world target substitution or camera mutation. */
public final class MinecraftFrameOutputs {
    /**
     * View id for the player's final post-GUI composition.
     */
    public static final String MAIN_VIEW = "minecraft:main";
    private static final FramebufferScope.Restorer RESTORER = (read, draw, viewport) -> {
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, read);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, draw);
        RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
    };

    private static final FrameOutputRouter<FrameTexture> ROUTER = new FrameOutputRouter<>(
            RenderSystem::assertOnRenderThread, () -> new OutputFramebuffer(RESTORER));

    private MinecraftFrameOutputs() {}

    static FramebufferScope.Restorer restorer() { return RESTORER; }

    /**
     * Saves read/draw framebuffer bindings and viewport for a scoped operation on the render
     * thread. Close the returned scope to restore the saved state through Minecraft.
     * @return the closeable framebuffer-state scope
     */
    public static FramebufferScope preserveFramebuffer() {
        RenderSystem.assertOnRenderThread();
        return new FramebufferScope(RESTORER);
    }

    /**
     * Checks for at least one open, receiving subscription to a view on the render thread.
     * @param viewId producer id, including {@link #MAIN_VIEW}
     * @return true if that view currently has an active consumer
     */
    public static boolean hasOutputs(String viewId) {
        RenderSystem.assertOnRenderThread();
        return ROUTER.hasOutputs(viewId);
    }

    /**
     * Subscribes to the player's completed, post-GUI frame.
     * @param mode presentation behavior for this consumer
     * @param consumer synchronous render-thread listener borrowing the shared read-only texture
     * @return the subscription to suspend or close
     */
    public static FrameOutputRouter<FrameTexture>.Registration open(FrameOutputMode mode,
                                                                    Consumer<OutputFrame<FrameTexture>> consumer) {
        return open(MAIN_VIEW, mode, consumer);
    }

    /**
     * Subscribes to a completed named view. The first actual captured frame allocates storage;
     * receiving consumers of the same view share its read-only frame.
     * @param viewId nonblank view id used by the producer
     * @param mode presentation behavior for this consumer
     * @param consumer synchronous render-thread frame listener
     * @return the subscription to suspend or close
     * @throws IllegalArgumentException if the view id is null or blank
     */
    public static FrameOutputRouter<FrameTexture>.Registration open(String viewId, FrameOutputMode mode,
                                                                    Consumer<OutputFrame<FrameTexture>> consumer) {
        RenderSystem.assertOnRenderThread();
        return ROUTER.register(viewId, mode, consumer);
    }

    /**
     * Publishes a final composition on the render thread, restoring framebuffer bindings and the
     * viewport when the scoped operation exits. Delivery failures are logged and retained in the result.
     * @param viewId id of the completed view
     * @param width output width in framebuffer pixels
     * @param height output height in framebuffer pixels
     * @param blitter draws the composed image into the currently bound destination
     * @return delivery count, screen-presentation decision and collected failures
     */
    public static FrameOutputRouter.Delivery publish(String viewId, int width, int height, FrameBlitter blitter) {
        RenderSystem.assertOnRenderThread();
        FrameOutputRouter.Delivery delivery;
        try (var ignored = new FramebufferScope(RESTORER)) {
            delivery = ROUTER.publish(viewId, width, height, blitter);
        }
        for (Exception failure : delivery.failures()) {
            LogUtils.getLogger().error("Frame output failed and was detached for view {}", viewId, failure);
        }
        return delivery;
    }

    /**
     * Presents the player's final image. Without a receiving subscription it draws straight to
     * screen; otherwise it publishes first, then draws to screen unless an active exclusive delivery
     * suppressed ordinary presentation.
     * @param width presentation width in framebuffer pixels
     * @param height presentation height in framebuffer pixels
     * @param blitter draws the final composition for capture or ordinary presentation
     */
    public static void presentMain(int width, int height, FrameBlitter blitter) {
        if (!ROUTER.hasOutputs(MAIN_VIEW)) {
            blitter.draw(width, height);
            return;
        }
        if (!publish(MAIN_VIEW, width, height, blitter).suppressScreen()) blitter.draw(width, height);
    }

    /**
     * Closes the shared frame router on the render thread before Minecraft releases its display
     * resources. Cleanup exceptions are reported through the logger.
     */
    public static void shutdown() {
        RenderSystem.assertOnRenderThread();
        try { ROUTER.close(); }
        catch (Exception failure) { LogUtils.getLogger().error("Could not release all frame outputs", failure); }
    }
}

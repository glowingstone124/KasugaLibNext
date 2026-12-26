package cn.kycraft.lattice.rendering.models.mc.backend;

import cn.kycraft.lattice.rendering.models.mc.scene.CachedBlockGeometry;
import cn.kycraft.lattice.rendering.models.mc.scene.DiscardedVertices;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.models.uml.backend.DepthBias;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.RenderType;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

/** Posed geometry borrowed for one world view. No animation updates during light or peel replays. */
public final class ModelShadowBatch implements CachedBlockGeometry.Sink {
    private record ModelDraw(BackendInstance instance, PoseStack.Pose pose, ModelRenderPass pass) {}
    private record BlockDraw(CachedBlockGeometry.Layer layer, Matrix4f pose) {}
    private final List<ModelDraw> models = new ArrayList<>();
    private final List<BlockDraw> blocks = new ArrayList<>();

    /**
     * Forgets all recorded draws without closing the borrowed geometry.
     */
    public void clear() {
        models.clear();
        blocks.clear();
    }

    /**
     * Checks whether this batch holds any recorded draw, including a layer closed since capture.
     *
     * @return true if both the model and block draw lists are empty
     */
    public boolean isEmpty() { return models.isEmpty() && blocks.isEmpty(); }

    void record(BackendInstance instance, PoseStack.Pose pose, ModelRenderPass pass) {
        models.add(new ModelDraw(instance, pose.copy(), pass));
    }

    /**
     * Returns a sink that discards individually submitted vertices. Cached block geometry
     * can instead be recorded through {@link #drawCached}.
     *
     * @param type requested render type
     * @return the discard sink for every render type
     */
    @Override public VertexConsumer getBuffer(RenderType type) { return DiscardedVertices.INSTANCE; }
    /**
     * Requests the original cached vertices for shadow replay.
     *
     * @return false; capture does not require a camera-sorted translucent submission
     */
    @Override public boolean needsTranslucentSort() { return false; }

    /**
     * Borrows a layer with the standard Minecraft block vertex format and records a copy
     * of its current pose matrix. Other formats are skipped.
     *
     * @param layer cached geometry to consider for replay
     * @param context source draw whose current pose places the layer
     */
    @Override public void drawCached(CachedBlockGeometry.Layer layer, MinecraftModelSource.Context context) {
        if (layer.type().format() == DefaultVertexFormat.BLOCK) {
            blocks.add(new BlockDraw(layer, new Matrix4f(context.pose().last().pose())));
        }
    }

    /**
     * Replays the retained block layers first, then the prepared model passes, skipping
     * closed geometry. The block render state is set up and cleared around the layer loop.
     * The translucent filter applies only to recorded model passes.
     *
     * @param view view matrix for replay; multiplied by each recorded block pose
     * @param projection projection matrix for the replay
     * @param modelType render type for prepared model draws
     * @param blockType render type supplying state for cached block draws
     * @param translucent true to draw only translucent model passes; false to draw all recorded model passes
     */
    public void draw(Matrix4f view, Matrix4f projection, RenderType modelType, RenderType blockType,
                     boolean translucent) {
        if (!blocks.isEmpty()) {
            blockType.setupRenderState();
            try {
                Matrix4f transform = new Matrix4f();
                for (BlockDraw draw : blocks) {
                    if (draw.layer.isClosed()) continue;
                    draw.layer.draw(transform.set(view).mul(draw.pose), projection);
                }
            } finally {
                blockType.clearRenderState();
            }
        }
        for (ModelDraw draw : models) {
            if (draw.instance.getModel().isClosed()) continue;
            if (translucent && draw.pass != ModelRenderPass.TRANSLUCENT) continue;
            draw.instance.drawPreparedBuffer(draw.pass, draw.pose, modelType, view, projection,
                    0, 1, OitRenderer.NORMAL, DepthBias.NONE);
        }
    }
}

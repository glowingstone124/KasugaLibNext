package cn.kycraft.lattice.rendering.models.mc.scene;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import java.util.Optional;

import java.util.List;
import java.util.Objects;

/**
 * Render-thread-owned model, backed by native Minecraft/mod renderers or UML geometry.
 * Snapshot once per draw; neither the preview nor an adapter may tick or modify a live world.
 * A preview owns the source passed to it. Borrowed game entities/templates remain caller-owned.
 */
public interface MinecraftModelSource extends AutoCloseable {
    Snapshot snapshot(LayerLayout layout, float partialTick);

    /**
     * Creates a snapshot that retains per-layer parts when the model is assembled.
     *
     * @param layout layer layout
     * @param partialTick render partial tick
     * @return model snapshot
     */
    default Snapshot snapshotLayers(LayerLayout layout, float partialTick) { return snapshot(layout, partialTick); }

    /**
     * Returns nonempty source-local layer coordinates.
     *
     * @param axis axis used to group layers
     * @return sorted layer coordinates
     */
    default List<Integer> layerCoordinates(LayerLayout.Axis axis) {
        var frame = snapshot(LayerLayout.ASSEMBLED.axis(axis).separation(.000001), 0);
        return frame == null ? List.of() : frame.parts().stream().map(Part::layer).distinct().sorted().toList();
    }

    /**
     * Counts source blocks by layer and block type.
     *
     * @param axis axis used to group blocks
     * @return block counts, or an empty map for sources without block data
     */
    default java.util.Map<Integer, java.util.Map<net.minecraft.resources.ResourceLocation, Integer>> blockStatistics(LayerLayout.Axis axis) {
        return java.util.Map.of();
    }

    @Override default void close() {}

    @FunctionalInterface
    interface Renderer {
        void render(Context context);
    }

    /**
     * Source block coordinates are stable. Location is in the caller's display coordinate system.
     *
     * @param position source block position
     * @param state source block state
     * @param location hit location in display coordinates
     * @param face hit face
     */
    record BlockHit(BlockPos position, BlockState state, Vec3 location, Direction face) {}
    @FunctionalInterface interface Picker { Optional<BlockHit> pick(Vec3 from, Vec3 to); }

    /** Applies exactly the same affine placement used to draw a source or exploded layer. */
    /**
     * Wraps a source-local picker with the affine placement used for rendering.
     *
     * @param placement source-to-display affine transform
     * @param picker source-local picker
     * @return picker that accepts and returns display-space coordinates
     * @throws IllegalArgumentException when the placement is non-affine or non-invertible
     */
    static Picker placedPicker(Matrix4fc placement, Picker picker) {
        var forward = new Matrix4f(placement); var inverse = new Matrix4f(forward).invert();
        if (!forward.isFinite() || !forward.isAffine() || !inverse.isFinite()) throw new IllegalArgumentException("Invalid pick placement");
        return (from, to) -> picker.pick(point(inverse, from), point(inverse, to))
                .map(hit -> new BlockHit(hit.position(), hit.state(), point(forward, hit.location()), hit.face()));
    }
    private static Vec3 point(Matrix4fc matrix, Vec3 point) {
        var result = matrix.transformPosition(new Vector3f((float) point.x, (float) point.y, (float) point.z));
        return new Vec3(result.x, result.y, result.z);
    }

    /**
     * Pose includes the view and source transform. Projection is supplied explicitly for UML draws.
     *
     * @param pose current pose stack
     * @param buffers vertex buffer source
     * @param projection projection matrix
     * @param partialTick render partial tick
     * @param packedLight packed light value
     * @param modelView model-view matrix
     */
    record Context(PoseStack pose, MultiBufferSource buffers, Matrix4f projection, float partialTick, int packedLight, Matrix4f modelView) {
        public Context(PoseStack pose, MultiBufferSource buffers, Matrix4f projection, float partialTick, int packedLight) {
            this(pose, buffers, projection, partialTick, packedLight, new Matrix4f());
        }
    }

    /**
     * Renderer and bounds describe one frame. Borrowed callbacks are valid until the next snapshot or close.
     *
     * @param id part id
     * @param layer layer coordinate
     * @param bounds part bounds
     * @param renderer part renderer
     * @param picker part picker
     */
    record Part(String id, int layer, ModelBounds bounds, Renderer renderer, Picker picker) {
        public Part(String id, int layer, ModelBounds bounds, Renderer renderer) {
            this(id, layer, bounds, renderer, (from, to) -> Optional.empty());
        }
        public Part {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(bounds, "bounds");
            Objects.requireNonNull(renderer, "renderer");
            Objects.requireNonNull(picker, "picker");
        }
    }

    /**
     * Empty parts mean no visible layers. Bounds still describe the full exploded model for stable framing.
     *
     * @param bounds complete snapshot bounds
     * @param parts renderable parts
     */
    record Snapshot(ModelBounds bounds, List<Part> parts) {
        public Snapshot {
            Objects.requireNonNull(bounds, "bounds");
            parts = List.copyOf(parts);
        }
        public void render(Context context) {
            for (Part part : parts) part.renderer().render(context);
        }
        public Optional<BlockHit> pick(Vec3 from, Vec3 to) {
            return parts.stream().map(part -> part.picker().pick(from, to)).flatMap(Optional::stream)
                    .min(java.util.Comparator.comparingDouble(hit -> hit.location().distanceToSqr(from)));
        }
    }
}

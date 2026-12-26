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
    /**
     * Samples the model for a draw without advancing the source. Renderers and pickers in the returned parts are borrowed for this frame.
     *
     * @param layout layer axis, selection and spacing
     * @param partialTick interpolation fraction to sample
     * @return the sampled bounds and parts, or {@code null} when the source has no available snapshot
     */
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

    /**
     * Releases resources owned by this source. The default has no resources to release.
     */
    @Override default void close() {}

    /**
     * Draws one borrowed part into a caller-supplied render context.
     */
    @FunctionalInterface
    interface Renderer {
        /**
         * Emits this part using the transforms, buffers and lighting supplied for the frame.
         *
         * @param context borrowed state for this draw
         */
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
    /**
     * Handles segment picking in the same coordinate system as the part.
     */
    @FunctionalInterface interface Picker {
        /**
         * Picks a source block along the segment between the supplied endpoints.
         *
         * @param from segment start
         * @param to segment end
         * @return the selected block and hit position, or empty for a miss
         */
        Optional<BlockHit> pick(Vec3 from, Vec3 to);
    }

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
        /**
         * Creates a context with a new identity model-view matrix; other drawing state is retained by reference.
         *
         * @param pose caller-owned stack containing the view and source transform
         * @param buffers buffer source for native geometry
         * @param projection projection matrix for this draw
         * @param partialTick interpolation fraction for this frame
         * @param packedLight packed Minecraft lighting value
         */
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
        /**
         * Creates a render-only part; its default picker always returns an empty result.
         *
         * @param id source-defined identifier for the part
         * @param layer source-local layer coordinate of the part
         * @param bounds displayed bounds of the part
         * @param renderer borrowed draw callback for this snapshot
         * @throws NullPointerException if the ID, bounds or renderer is null
         */
        public Part(String id, int layer, ModelBounds bounds, Renderer renderer) {
            this(id, layer, bounds, renderer, (from, to) -> Optional.empty());
        }
        /**
         * Retains the supplied bounds and callbacks after checking them.
         *
         * @param id source-defined identifier for the part
         * @param layer source-local layer coordinate of the part
         * @param bounds displayed bounds of the part
         * @param renderer borrowed draw callback for this snapshot
         * @param picker borrowed hit-test callback for this snapshot
         * @throws NullPointerException if the ID, bounds, renderer or picker is null
         */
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
        /**
         * Takes an unmodifiable copy of the list; the parts and their frame callbacks are shared.
         *
         * @param bounds framing bounds of the full displayed model
         * @param parts visible parts in render order
         * @throws NullPointerException if the bounds, list or a list element is null
         */
        public Snapshot {
            Objects.requireNonNull(bounds, "bounds");
            parts = List.copyOf(parts);
        }
        /**
         * Renders each part once, in list order, forwarding the same context.
         *
         * @param context drawing state supplied to every callback
         */
        public void render(Context context) {
            for (Part part : parts) part.renderer().render(context);
        }
        /**
         * Asks every visible part to pick the segment, then chooses the reported hit closest to its start by squared display-space distance.
         *
         * @param from segment start in the snapshot coordinate system
         * @param to segment end in the same coordinate system
         * @return the nearest reported hit, or empty when every picker misses
         */
        public Optional<BlockHit> pick(Vec3 from, Vec3 to) {
            return parts.stream().map(part -> part.picker().pick(from, to)).flatMap(Optional::stream)
                    .min(java.util.Comparator.comparingDouble(hit -> hit.location().distanceToSqr(from)));
        }
    }
}

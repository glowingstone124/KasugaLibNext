package cn.kycraft.lattice.rendering.models.mc.backend.schedule;

import com.mojang.blaze3d.vertex.PoseStack;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Bridges a UML model to vanilla's block-entity dispatch.
 *
 * <p>Vanilla decides per frame whether a {@code BlockEntityRenderer} runs:
 * the section frustum test ({@code ClientHooks.isBlockEntityRendererVisible})
 * plus this renderer's {@link #shouldRender} view-distance check gate
 * {@code BlockEntityRenderDispatcher.render}. Reaching {@link #render(T, float, PoseStack, MultiBufferSource, int, int)}
 * therefore proves vanilla visibility, and that is exactly what we forward to
 * the {@link ModelRenderScheduler}: instances mounted with
 * {@code RenderScheduleMode.VANILLA_RENDERER} are drawn by the global
 * AFTER_BLOCK_ENTITIES pipeline only on frames their block entity actually rendered
 * — otherwise sampling and upload are skipped entirely.</p>
 *
 * <p>Register with {@code BlockEntityRenderers.register(type, context ->
 * new UmlBlockEntityRenderer<>(context, be -> ...model...)}) after mounting
 * the model with the scheduler mode above.</p>
 *
 * @param <T> block-entity type rendered by this bridge
 */
public final class UmlBlockEntityRenderer<T extends BlockEntity> implements BlockEntityRenderer<T> {

    /**
     * Resolves which mounted instance this block entity drives this frame.
     *
     * @param <T> block-entity type accepted by the resolver
     */
    @FunctionalInterface
    public interface ModelResolver<T extends BlockEntity> {
        /**
         * Returns the model for this invocation. The bridge skips an absent or closed instance.
         * @param blockEntity block entity currently being rendered
         * @return mounted model, or null when this block entity has none
         */
        @Nullable ModelInstance resolve(T blockEntity);
    }

    private final ModelResolver<T> resolver;
    private final int viewDistance;

    /**
     * Creates a bridge with the default 64-block view distance.
     * @param resolver lookup for the model mounted on each rendered block entity
     * @throws NullPointerException if the resolver is null
     */
    public UmlBlockEntityRenderer(ModelResolver<T> resolver) {
        this(resolver, 64);
    }

    /**
     * Creates the default 64-block bridge from a vanilla block-entity renderer factory.
     * @param context vanilla factory context; model lookup is supplied entirely by the resolver
     * @param resolver lookup for the model mounted on each rendered block entity
     * @throws NullPointerException if the resolver is null
     */
    public UmlBlockEntityRenderer(BlockEntityRendererProvider.Context context,
                                  ModelResolver<T> resolver) {
        this(resolver, 64);
    }

    /**
     * Creates a bridge with a custom vanilla view-distance limit.
     * @param resolver lookup for the model mounted on each rendered block entity
     * @param viewDistance radius in blocks, clamped to a minimum of one
     * @throws NullPointerException if the resolver is null
     */
    public UmlBlockEntityRenderer(ModelResolver<T> resolver, int viewDistance) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.viewDistance = Math.max(1, viewDistance);
    }

    /**
     * Marks the resolved model when vanilla reaches this block entity and its instance is open.
     * The global model pipeline handles the geometry, independently of the vanilla draw arguments.
     * @param blockEntity dispatched block entity passed to the resolver
     * @param partialTick vanilla tick interpolation fraction
     * @param poseStack vanilla render pose stack
     * @param bufferSource vanilla geometry buffers
     * @param packedLight vanilla packed light value
     * @param packedOverlay vanilla packed overlay value
     */
    @Override
    public void render(T blockEntity, float partialTick, PoseStack poseStack,
                       MultiBufferSource bufferSource, int packedLight, int packedOverlay) {
        ModelInstance instance = resolver.resolve(blockEntity);
        if (instance != null && !instance.isClosed()) {
            ModelRenderScheduler.markRenderedThisFrame(instance);
        }
    }

    /**
     * Supplies the radius used by the vanilla block-entity visibility check.
     * @return configured view distance in blocks, always at least one
     */
    @Override
    public int getViewDistance() {
        return viewDistance;
    }
}

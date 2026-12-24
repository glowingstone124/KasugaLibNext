package cn.kycraft.lattice.rendering.models.mc.backend.schedule;

import com.mojang.blaze3d.vertex.PoseStack;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import org.jetbrains.annotations.Nullable;

/**
 * Bridges a UML model to vanilla's entity dispatch.
 *
 * <p>Vanilla collects an entity into the render queue only when
 * {@link EntityRenderer#shouldRender} passes — tracking distance via
 * {@code EntityType.getClientTrackingRange} plus the section frustum test.
 * When the entity is culled, this renderer's {@code render()} is never
 * invoked; by marking the model there, instances mounted with
 * {@code RenderScheduleMode.VANILLA_RENDERER} inherit exactly vanilla's
 * scheduling: culled entities neither sample nor draw.</p>
 *
 * <p>The base implementation performs no drawing itself (the global pipeline
 * draws the model); subclasses may override {@link #render} and call
 * {@code super.render} to add vanilla parts on top, and must still supply
 * {@link #getTextureLocation} for vanilla UI overlays (e.g. spectator menu).</p>
 *
 * @param <T> entity type rendered by this bridge
 */
public abstract class UmlModelEntityRenderer<T extends Entity> extends EntityRenderer<T> {

    /**
     * Creates the vanilla renderer that supplies the entity dispatcher and font used for decorations.
     * @param context vanilla entity-renderer factory context
     */
    protected UmlModelEntityRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    /**
     * Looks up the UML model for a vanilla entity. Both the public accessor and the render callback
     * read this lookup each time they run.
     * @param entity entity to inspect
     * @return resolved instance, or null when the entity has no mounted model
     */
    @Nullable
    protected abstract ModelInstance resolveModel(T entity);

    /**
     * Exposes the resolver's current result to other client systems. The caller can inspect
     * {@link ModelInstance#isClosed()} when it needs a live instance.
     * @param entity entity whose mounted model is requested
     * @return instance returned by the resolver, or null
     */
    @Nullable
    public final ModelInstance mountedModel(T entity) {
        return resolveModel(entity);
    }

    /**
     * Supplies the texture used by vanilla paths that ask for the entity's texture.
     * @param entity entity whose texture is requested
     * @return desired texture, or null to select the white fallback
     */
    protected abstract ResourceLocation modelTexture(T entity);

    /**
     * Resolves the texture requested by vanilla for this entity.
     * @param entity entity whose texture is requested
     * @return the model texture, or {@code minecraft:textures/misc/white.png} when the lookup returns null
     */
    @Override
    public ResourceLocation getTextureLocation(T entity) {
        ResourceLocation texture = modelTexture(entity);
        return texture != null ? texture : ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    }

    /**
     * Records a frame mark for every non-null model returned for the entity. This callback only
     * marks the instance; the model pipeline performs its own lifetime and draw checks.
     * @param entity dispatched entity passed to the resolver
     * @param entityYaw vanilla entity yaw in degrees
     * @param partialTick vanilla tick interpolation fraction
     * @param poseStack vanilla render pose stack
     * @param bufferSource vanilla geometry buffers
     * @param packedLight vanilla packed light value
     */
    @Override
    public void render(T entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        ModelInstance instance = resolveModel(entity);
        if (instance != null) {
            ModelRenderScheduler.markRenderedThisFrame(instance);
        }
    }

    /**
     * Delegates to the vanilla entity renderer's base draw path for decorations such as name tags.
     * Call this separately when a custom renderer also wants those details.
     * @param entity entity whose vanilla decorations should render
     * @param yaw entity yaw in degrees
     * @param partialTick vanilla tick interpolation fraction
     * @param pose current pose stack
     * @param buffers vanilla geometry buffers
     * @param light packed light value
     */
    protected final void renderVanillaDetails(T entity, float yaw, float partialTick,
                                              PoseStack pose, MultiBufferSource buffers, int light) {
        super.render(entity, yaw, partialTick, pose, buffers, light);
    }
}

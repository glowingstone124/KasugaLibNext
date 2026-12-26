package cn.kycraft.lattice.rendering.effect;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A client-side effect instance managed by an {@link EffectRenderPipeline}. */
public interface RenderEffect {

    /**
     * Advances the effect by one client tick.
     *
     * @param level client level containing the effect
     */
    void tick(ClientLevel level);

    /**
     * Reports whether the effect should remain in the effect pipeline.
     *
     * @return {@code true} while the effect is active
     */
    boolean isAlive();

    /**
     * Returns the interpolated world position for a render frame.
     *
     * @param partialTick fraction of the current client tick
     * @return interpolated world position
     */
    Vec3 position(float partialTick);

    /**
     * Returns the squared distance to an observer for sorting.
     *
     * @param partialTick fraction of the current client tick
     * @param observer observer world position
     * @return squared distance to the observer
     */
    default double distanceToSqr(float partialTick, Vec3 observer) {
        return position(partialTick).distanceToSqr(observer);
    }

    /**
     * Returns the interpolated world-space bounds of the effect.
     *
     * @param partialTick fraction of the current client tick
     * @return world-space effect bounds
     */
    AABB bounds(float partialTick);

    /**
     * Reports whether the effect is visible in the current world-render context.
     *
     * @param context world-render context containing the current frustum
     * @param partialTick fraction of the current client tick
     * @return {@code true} when the effect should be rendered
     */
    default boolean isVisible(WorldRenderPipelineContext context, float partialTick) {
        return context.frustum() == null || context.frustum().isVisible(bounds(partialTick));
    }
}

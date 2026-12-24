package cn.kycraft.lattice.rendering.effect.particle;

import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;

/**
 * Renders one complete instance batch. Backends may expand it into a shared Minecraft buffer today
 * or upload instance data and issue a hardware-instanced draw without changing the particle model.
 */
@FunctionalInterface
public interface ParticleBatchRenderer extends AutoCloseable {
    /**
     * Draws the supplied batch. The particle pipeline skips empty batches and reuses the buffer on
     * later frames; consume its rows during this call.
     *
     * @param instances visible instances in pipeline order, optionally sorted back to front
     * @param context world pass and camera context
     */
    void render(ParticleInstanceBuffer instances, WorldRenderPipelineContext context);

    /**
     * Releases resources owned by this renderer when the particle pipeline closes. The default
     * implementation has none to release.
     */
    @Override
    default void close() {
    }
}

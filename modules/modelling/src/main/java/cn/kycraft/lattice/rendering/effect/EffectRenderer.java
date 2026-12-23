package cn.kycraft.lattice.rendering.effect;

/**
 * GPU-side renderer shared by every instance in an effect pipeline.
 *
 * @param <T> effect type rendered by this renderer
 */
public interface EffectRenderer<T extends RenderEffect> {

    /**
     * Reports whether this renderer participates in the current world pass.
     *
     * @param context current world-render context
     * @return {@code true} when the renderer should draw
     */
    default boolean shouldRender(WorldRenderPipelineContext context) { return true; }

    /**
     * Begins a batch render.
     *
     * @param context current world-render context
     */
    default void begin(WorldRenderPipelineContext context) {}

    /**
     * Renders one effect instance.
     *
     * @param effect effect instance to render
     * @param context current world-render context
     */
    void render(T effect, WorldRenderPipelineContext context);

    /**
     * Ends a batch render.
     *
     * @param context current world-render context
     */
    default void end(WorldRenderPipelineContext context) {}
}

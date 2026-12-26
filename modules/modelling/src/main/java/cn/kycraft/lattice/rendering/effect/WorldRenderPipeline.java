package cn.kycraft.lattice.rendering.effect;

/**
 * A render-thread callback invoked at a registered world render stage.
 *
 * <p>Implementations may submit buffered geometry or perform immediate rendering. Any buffer
 * batch opened by an implementation must be ended by that implementation before returning.</p>
 */
@FunctionalInterface
public interface WorldRenderPipeline {

    /**
     * Renders the registered pass at the current world stage. Finish any buffer batch opened by
     * this callback before returning.
     *
     * @param context current view, stage and world rendering state
     */
    void render(WorldRenderPipelineContext context);
}

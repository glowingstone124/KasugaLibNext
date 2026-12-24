package cn.kycraft.lattice.rendering.effect.post;

/**
 * A render-thread callback for the registered post-processing stage. The standard registry
 * supplies a context for the active view and rebinds its main target after the callback, also on
 * failure.
 */
@FunctionalInterface
public interface PostProcessPass {
    /**
     * Processes the current view using its world context, main target and managed intermediate
     * targets.
     *
     * @param context resources and operations for this pass invocation
     */
    void process(PostProcessContext context);
}

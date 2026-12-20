package cn.kycraft.lattice.rendering.effect.post.graph;

/**
 * Executes one declared post-processing pass on the render thread.
 */
@FunctionalInterface
public interface PostProcessGraphPass {
    /**
     * Runs the pass after its dependencies have executed for the active view.
     * @param context resolved pass targets and shared state for this graph execution
     */
    void execute(PostProcessGraphContext context);
}

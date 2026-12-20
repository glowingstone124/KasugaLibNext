package cn.kycraft.lattice.rendering.effect.post.graph;

import cn.kycraft.lattice.rendering.effect.post.PostProcessContext;

/** Builds per-frame graph state and returns false to skip allocation and every pass. */
@FunctionalInterface
public interface PostProcessGraphPrepare {
    /**
     * Preparation callback that runs every frame without populating frame state.
     */
    PostProcessGraphPrepare ALWAYS = (context, frame) -> true;

    /**
     * Prepares shared frame state before the graph acquires targets and runs passes.
     * @param context post-processing context for the active view
     * @param frame fresh shared state for this graph invocation
     * @return {@code true} to acquire targets and execute passes, or {@code false} to skip both
     */
    boolean prepare(PostProcessContext context, PostProcessGraphFrame frame);
}

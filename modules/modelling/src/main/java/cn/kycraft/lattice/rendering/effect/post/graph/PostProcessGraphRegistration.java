package cn.kycraft.lattice.rendering.effect.post.graph;

import cn.kycraft.lattice.rendering.effect.PipelineRegistration;

/** Owned registration of one validated post-processing graph. */
public interface PostProcessGraphRegistration extends PipelineRegistration {
    /**
     * Returns the graph associated with this handle, including after the handle is closed.
     *
     * @return the graph supplied at registration
     */
    PostProcessGraph graph();
}

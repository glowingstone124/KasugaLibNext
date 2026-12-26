package cn.kycraft.lattice.rendering.effect;

import cn.kycraft.lattice.rendering.effect.pipeline.CompiledRenderPipeline;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;

/** Registration of one scheduled world or post-processing callback. */
public interface PipelineRegistration extends RenderRegistration {
    /**
     * Returns the descriptor for this render pipeline.
     *
     * @return render-pipeline descriptor
     */
    RenderPipelineDescriptor descriptor();

    /**
     * Returns the compiled pipeline used for rendering.
     *
     * @return compiled render pipeline
     */
    CompiledRenderPipeline compiledPipeline();
}

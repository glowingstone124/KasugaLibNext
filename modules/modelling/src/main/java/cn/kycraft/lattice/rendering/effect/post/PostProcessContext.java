package cn.kycraft.lattice.rendering.effect.post;

import com.mojang.blaze3d.pipeline.RenderTarget;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import net.minecraft.client.renderer.ShaderInstance;

import java.util.Objects;

/** Restricted context for one descriptor-driven post-processing pass. */
public final class PostProcessContext {
    private final WorldRenderPipelineContext world;
    private final PostProcessTargetPool targets;

    PostProcessContext(WorldRenderPipelineContext world, PostProcessTargetPool targets) {
        this.world = Objects.requireNonNull(world, "world");
        this.targets = Objects.requireNonNull(targets, "targets");
    }

    /**
     * Returns the world-render context for this pass.
     *
     * @return the context of the current view
     */
    public WorldRenderPipelineContext world() {
        return world;
    }

    /**
     * Returns the reusable target pool selected for the current view.
     *
     * @return the view's render-thread target pool
     */
    public PostProcessTargetPool targets() {
        return targets;
    }

    /**
     * Returns the main output of the view executing this pass.
     *
     * @return the current view's main framebuffer
     */
    public RenderTarget mainTarget() {
        return world.mainRenderTarget();
    }

    /**
     * Acquires a view-local target sized relative to {@link #mainTarget()}.
     *
     * @param descriptor target layout, sizing, and reuse key
     * @return the pooled target
     */
    public RenderTarget acquire(PostProcessTargetDescriptor descriptor) {
        return targets.acquire(descriptor, mainTarget());
    }

    /**
     * Copies the main target's color into a pooled target, using the descriptor's filter.
     *
     * @param descriptor layout, size, and filter of the capture target
     * @return the pooled target containing the color capture
     */
    public RenderTarget captureSceneColor(PostProcessTargetDescriptor descriptor) {
        RenderTarget target = acquire(descriptor);
        boolean linear = descriptor.filter() == PostProcessTargetDescriptor.TextureFilter.LINEAR;
        targets.copyColor(mainTarget(), target, linear);
        return target;
    }

    /**
     * Blits the full color viewport and leaves the source bound for drawing.
     *
     * @param source framebuffer to read
     * @param destination framebuffer to write
     * @param linearFilter whether to use linear rather than nearest-neighbor sampling
     * @throws IllegalArgumentException if source and destination are the same object
     */
    public void copyColor(RenderTarget source, RenderTarget destination, boolean linearFilter) {
        targets.copyColor(source, destination, linearFilter);
    }

    /**
     * Copies the source depth buffer and leaves the source bound for drawing.
     *
     * @param source framebuffer with the depth to copy
     * @param destination framebuffer receiving the depth
     * @throws IllegalArgumentException if either target lacks a depth attachment
     */
    public void copyDepth(RenderTarget source, RenderTarget destination) {
        targets.copyDepth(source, destination);
    }

    /**
     * Assigns the target's color texture ID to a shader sampler.
     *
     * @param shader shader receiving the sampler assignment
     * @param sampler sampler name in the shader
     * @param target framebuffer supplying the color texture
     */
    public void bindColorSampler(ShaderInstance shader, String sampler, RenderTarget target) {
        shader.setSampler(sampler, target.getColorTextureId());
    }

    /**
     * Assigns the target's depth texture ID to a shader sampler.
     *
     * @param shader shader receiving the sampler assignment
     * @param sampler sampler name in the shader
     * @param target framebuffer supplying the depth texture
     * @throws IllegalArgumentException if the target lacks a depth attachment
     */
    public void bindDepthSampler(ShaderInstance shader, String sampler, RenderTarget target) {
        if (!target.useDepth) throw new IllegalArgumentException("Render target has no depth attachment");
        shader.setSampler(sampler, target.getDepthTextureId());
    }

    /**
     * Creates a fullscreen pass builder for an already resolved shader.
     *
     * @param output framebuffer the pass will draw into
     * @param shader shader instance for this pass
     * @return a new builder for the output and shader
     */
    public FullscreenPassBuilder fullscreen(RenderTarget output, ShaderInstance shader) {
        return new FullscreenPassBuilder(output, shader);
    }

    /**
     * Creates a fullscreen pass builder using the handle's current shader instance
     * and parameter layout. Resolve the handle again after a resource reload.
     *
     * @param output framebuffer the pass will draw into
     * @param shader reload-aware handle to resolve for this pass
     * @return a new builder with the handle's parameter layout
     * @throws IllegalStateException if the handle has no loaded shader
     */
    public FullscreenPassBuilder fullscreen(RenderTarget output, RenderShaderHandle shader) {
        RenderShaderHandle handle = Objects.requireNonNull(shader, "shader");
        return fullscreen(output, handle.require()).parameters(handle.parameters());
    }

    /**
     * Binds the current view's main target for drawing and resets the viewport to its dimensions.
     */
    public void restoreMainTarget() {
        mainTarget().bindWrite(true);
    }
}

package cn.kycraft.lattice.rendering.effect.post.graph;

import com.mojang.blaze3d.pipeline.RenderTarget;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.post.FullscreenPassBuilder;
import cn.kycraft.lattice.rendering.effect.post.PostProcessContext;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import net.minecraft.client.renderer.ShaderInstance;

import java.util.Map;
import java.util.Objects;

/** Runtime view restricted to the resources declared by the active graph pass. */
public final class PostProcessGraphContext {
    private final PostProcessContext post;
    private final PostProcessGraphPassDescriptor pass;
    private final Map<PostProcessGraphTarget, RenderTarget> targets;
    private final PostProcessGraphFrame frame;

    PostProcessGraphContext(PostProcessContext post, PostProcessGraphPassDescriptor pass,
                            Map<PostProcessGraphTarget, RenderTarget> targets,
                            PostProcessGraphFrame frame) {
        this.post = Objects.requireNonNull(post, "post");
        this.pass = Objects.requireNonNull(pass, "pass");
        this.targets = Objects.requireNonNull(targets, "targets");
        this.frame = Objects.requireNonNull(frame, "frame");
    }

    /**
     * Returns the current pass declaration.
     * @return the descriptor whose read and write sets govern this context
     */
    public PostProcessGraphPassDescriptor pass() {
        return pass;
    }

    /**
     * Returns the world render context of the active view.
     * @return the same context used by the enclosing post-processing pass
     */
    public WorldRenderPipelineContext world() {
        return post.world();
    }

    /**
     * Exposes shared state populated by preparation and earlier passes in this execution.
     * @return the shared frame state
     */
    public PostProcessGraphFrame frame() {
        return frame;
    }

    /**
     * Resolves a declared input for this pass.
     * @param target a logical input target
     * @return the render target allocated or supplied for this view
     * @throws IllegalStateException if read access was not declared or the target is unavailable
     */
    public RenderTarget read(PostProcessGraphTarget target) {
        Objects.requireNonNull(target, "target");
        if (!pass.reads().contains(target)) {
            throw new IllegalStateException("Pass " + pass.id() + " did not declare read access to " + target);
        }
        return resolve(target);
    }

    /**
     * Resolves a declared output for this pass.
     * @param target a logical output target
     * @return the render target allocated or supplied for this view
     * @throws IllegalStateException if write access was not declared or the target is unavailable
     */
    public RenderTarget write(PostProcessGraphTarget target) {
        Objects.requireNonNull(target, "target");
        if (!pass.writes().contains(target)) {
            throw new IllegalStateException("Pass " + pass.id() + " did not declare write access to " + target);
        }
        return resolve(target);
    }

    /**
     * Blits color between a declared input and output.
     * @param source source declared for reads
     * @param destination destination declared for writes
     * @param linearFilter whether to use linear filtering instead of nearest-neighbor sampling
     */
    public void copyColor(PostProcessGraphTarget source, PostProcessGraphTarget destination,
                          boolean linearFilter) {
        post.copyColor(read(source), write(destination), linearFilter);
    }

    /**
     * Blits depth between a declared input and output with depth attachments.
     * @param source source declared for reads
     * @param destination destination declared for writes
     */
    public void copyDepth(PostProcessGraphTarget source, PostProcessGraphTarget destination) {
        post.copyDepth(read(source), write(destination));
    }

    /**
     * Starts a fullscreen draw into a declared output using a resolved shader.
     * @param output logical target declared for writes
     * @param shader shader instance for the draw
     * @return a builder targeting the resolved output
     */
    public FullscreenPassBuilder fullscreen(PostProcessGraphTarget output, ShaderInstance shader) {
        return post.fullscreen(write(output), shader);
    }

    /**
     * Starts a fullscreen draw with the handle's current shader and parameters.
     * @param output logical target declared for writes
     * @param shader handle resolved when this builder is created
     * @return a builder targeting the resolved output
     */
    public FullscreenPassBuilder fullscreen(PostProcessGraphTarget output, RenderShaderHandle shader) {
        return post.fullscreen(write(output), shader);
    }

    /** Raw escape hatch for integrations that need APIs not covered by this graph context. */
    public PostProcessContext raw() {
        return post;
    }

    private RenderTarget resolve(PostProcessGraphTarget target) {
        RenderTarget resolved = targets.get(target);
        if (resolved == null) throw new IllegalStateException("Graph target is not allocated: " + target);
        return resolved;
    }
}

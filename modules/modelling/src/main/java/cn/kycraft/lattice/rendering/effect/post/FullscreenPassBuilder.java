package cn.kycraft.lattice.rendering.effect.post;

import com.mojang.blaze3d.pipeline.RenderTarget;
import net.minecraft.client.renderer.ShaderInstance;
import cn.kycraft.lattice.rendering.effect.shader.ShaderParameterBlock;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.buf.tbo.TBOBuffer;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/** Declarative one-shot fullscreen draw with feedback validation. */
public final class FullscreenPassBuilder {
    private static final Consumer<ShaderInstance> NO_UNIFORMS = ignored -> {};

    private final RenderTarget output;
    private final ShaderInstance shader;
    private final Map<String, Object> samplers = new LinkedHashMap<>();
    private Consumer<ShaderInstance> uniformSetup = NO_UNIFORMS;
    private ShaderParameterBlock parameters;
    private boolean samplesOutput;

    FullscreenPassBuilder(RenderTarget output, ShaderInstance shader) {
        this.output = Objects.requireNonNull(output, "output");
        this.shader = Objects.requireNonNull(shader, "shader");
    }

    /**
     * Assigns the first color attachment of an input target.
     *
     * @param name sampler name in the shader
     * @param input target supplying color attachment zero
     * @return this builder
     */
    public FullscreenPassBuilder colorSampler(String name, RenderTarget input) {
        return colorSampler(name, input, 0);
    }

    /**
     * Assigns a color attachment of an input target. Attachment zero also accepts ordinary targets.
     *
     * @param name sampler name in the shader
     * @param input target supplying the color texture
     * @param attachment zero-based color attachment index
     * @return this builder
     */
    public FullscreenPassBuilder colorSampler(String name, RenderTarget input, int attachment) {
        Objects.requireNonNull(input, "input");
        int texture;
        if (input instanceof MultiAttachmentRenderTarget mrt) texture = mrt.colorTexture(attachment);
        else if (attachment == 0) texture = input.getColorTextureId();
        else throw new IllegalArgumentException("Render target has no color attachment " + attachment);
        samplesOutput |= input == output;
        samplers.put(Objects.requireNonNull(name, "name"), texture);
        return this;
    }

    /**
     * Assigns the depth texture of an input target.
     *
     * @param name sampler name in the shader
     * @param input target with a depth attachment
     * @return this builder
     * @throws IllegalArgumentException if the input has no depth attachment
     */
    public FullscreenPassBuilder depthSampler(String name, RenderTarget input) {
        Objects.requireNonNull(input, "input");
        if (!input.useDepth) throw new IllegalArgumentException("Render target has no depth attachment");
        samplesOutput |= input == output;
        samplers.put(Objects.requireNonNull(name, "name"), input.getDepthTextureId());
        return this;
    }

    /**
     * Assigns an externally owned texture. The caller keeps it alive through the draw
     * and ensures it does not alias an output attachment.
     *
     * @param name sampler name in the shader
     * @param textureId OpenGL texture ID
     * @return this builder
     */
    public FullscreenPassBuilder textureSampler(String name, int textureId) {
        samplers.put(Objects.requireNonNull(name, "name"), textureId);
        return this;
    }

    /**
     * Assigns a Lattice texture buffer to a shader's samplerBuffer uniform.
     *
     * @param name sampler name in the shader
     * @param buffer texture buffer providing the samples
     * @return this builder
     */
    public FullscreenPassBuilder bufferSampler(String name, TBOBuffer buffer) {
        samplers.put(Objects.requireNonNull(name, "name"), Objects.requireNonNull(buffer, "buffer"));
        return this;
    }

    /**
     * Appends uniform setup to run in registration order before the draw.
     *
     * @param setup callback that receives the shader instance during drawing
     * @return this builder
     */
    public FullscreenPassBuilder uniforms(Consumer<ShaderInstance> setup) {
        Objects.requireNonNull(setup, "setup");
        uniformSetup = uniformSetup == NO_UNIFORMS ? setup : uniformSetup.andThen(setup);
        return this;
    }

    /**
     * Replaces the exposed-parameter values bound by this pass.
     *
     * @param value parameter block to apply during drawing
     * @return this builder
     */
    public FullscreenPassBuilder parameters(ShaderParameterBlock value) {
        parameters = Objects.requireNonNull(value, "value");
        return this;
    }

    /**
     * Runs the fullscreen pass on the render thread with the configured samplers and uniforms.
     * The builder checks feedback when a target was supplied directly as a color or depth input.
     *
     * @param clearOutput whether to clear the output before drawing
     * @throws IllegalStateException if the output target was supplied directly as a color or depth input
     */
    public void draw(boolean clearOutput) {
        if (samplesOutput) {
            throw new IllegalStateException("A fullscreen pass cannot sample from its output RenderTarget");
        }
        FullscreenPassRenderer.draw(output, shader, clearOutput, samplers, uniformSetup, parameters);
    }
}

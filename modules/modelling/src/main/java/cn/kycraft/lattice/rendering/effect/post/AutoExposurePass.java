package cn.kycraft.lattice.rendering.effect.post;

import cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar;
import cn.kycraft.lattice.rendering.effect.post.PostProcessTargetDescriptor.ColorFormat;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import cn.kycraft.lattice.rendering.effect.shader.ShaderRegistration;
import cn.kycraft.lattice.rendering.output.camera.CameraExposure;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.Objects;
import java.util.WeakHashMap;

/**
 * Optional, render-thread-only automatic exposure. Meters the mean linear luminance of a
 * 16 by 16 grid on the GPU, adapts in stops and scales straight RGB while preserving alpha.
 * The two one-pixel history buffers belong to the current view's post-process pool.
 * The first frame of a new view or shader generation takes its target exposure immediately.
 *
 * <p>Register this object as a post-process callback for the whole world, or call
 * {@link #apply} with separate input and output graph targets for an isolated layer.
 * Use {@link CameraExposure} directly when the scene already supplies a luminance estimate.
 */
public final class AutoExposurePass implements PostProcessPass, AutoCloseable {
    private static final ResourceLocation PROGRAM = ResourceLocation.fromNamespaceAndPath("lattice", "exposure/adapt");

    /** Transfer function of the RGB values returned by the sampler and written by the shader. */
    public enum Encoding {
        /** Linear RGB, including floating point HDR targets and automatic hardware conversions. */
        LINEAR,
        /** Manually decode and re-encode sRGB in a non-converting target. */
        SRGB
    }

    private static final class History {
        long timestamp;
        long generation;
        boolean initialized;
        boolean swap;
    }

    private final CameraExposure.Settings settings;
    private final Encoding encoding;
    private final ShaderRegistration shader;
    private final PostProcessTargetDescriptor capture;
    private final PostProcessTargetDescriptor first;
    private final PostProcessTargetDescriptor second;
    // Target identity follows the pool's view lifetime. The values never retain a target.
    private final Map<RenderTarget, History> views = new WeakHashMap<>();
    private boolean closed;

    /**
     * Registers the resource-backed shader. Keep the pass alive for the calling pipeline's
     * lifetime and close it after removing the callback, for example using a render scope.
     *
     * @param registrar registry that owns the shader
     * @param id unique shader id, also reserves the target ids under {@code id/}
     * @param settings key, gain limits and adaptation times
     * @param encoding transfer function of the input and output RGB channels
     */
    public AutoExposurePass(RenderPipelineRegistrar registrar, ResourceLocation id,
                            CameraExposure.Settings settings, Encoding encoding) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.encoding = Objects.requireNonNull(encoding, "encoding");
        capture = PostProcessTargetDescriptor.builder(id.withSuffix("/scene")).screenScale(1)
                .colorAttachments(encoding == Encoding.LINEAR ? ColorFormat.RGBA16F : ColorFormat.RGBA8).build();
        first = PostProcessTargetDescriptor.builder(id.withSuffix("/first")).fixedSize(1, 1)
                .colorAttachments(ColorFormat.RGBA32F).build();
        second = first.withId(id.withSuffix("/second"));
        shader = registrar.shader(RenderShaderDescriptor.builder(id, DefaultVertexFormat.BLIT_SCREEN)
                .factory((resources, ignored, format) -> new ShaderInstance(resources, PROGRAM, format)).build());
    }

    /**
     * Captures the current view's main colour and applies exposure back to the main target.
     * While the shader is unavailable the original image remains intact.
     *
     * @param context current render-thread callback
     */
    @Override
    public void process(PostProcessContext context) {
        if (closed || !shader.handle().isReady()) return;
        apply(context, context.captureSceneColor(capture), context.mainTarget(), System.nanoTime());
    }

    /**
     * Meters and exposes a selected layer. Use once per view per frame and supply a separate
     * pass for each independent layer. The caller owns both targets and restores its framebuffer
     * after drawing. Only the output colour attachment is written.
     *
     * @param context post-process context of this view, or a graph context's raw post context
     * @param source readable, resolved image with straight RGB
     * @param output distinct destination with the same transfer function
     * @param nowNanos monotonic frame timestamp in nanoseconds
     * @return true if drawn, false if closed or awaiting shader load, leaving the output unchanged
     * @throws IllegalArgumentException if the source and output share a colour texture
     */
    public boolean apply(PostProcessContext context, RenderTarget source, RenderTarget output, long nowNanos) {
        RenderSystem.assertOnRenderThread();
        RenderShaderHandle handle = shader.handle();
        if (closed || !handle.isReady()) return false;
        if (source.getColorTextureId() == output.getColorTextureId()) {
            throw new IllegalArgumentException("Exposure requires a distinct destination");
        }
        RenderTarget a = context.acquire(first);
        RenderTarget b = context.acquire(second);
        History history = views.computeIfAbsent(a, ignored -> new History());
        boolean reset = !history.initialized || history.generation != handle.generation();
        long elapsed = reset ? 0 : nowNanos - history.timestamp;
        RenderTarget previous = history.swap ? b : a;
        RenderTarget next = history.swap ? a : b;
        if (reset || elapsed > 0) {
            context.fullscreen(next, handle)
                    .colorSampler("Scene", source).colorSampler("Exposure", previous)
                    .uniforms(program -> {
                        configure(program, true);
                        program.safeGetUniform("Meter").set((float)(Math.log(settings.key()) / Math.log(2)),
                                (float)settings.minimumEv(), (float)settings.maximumEv());
                        program.safeGetUniform("Response").set(reset ? -1f : (float)settings.response(elapsed, true),
                                (float)settings.response(elapsed, false));
                    }).draw(false);
            history.swap = !history.swap;
            history.initialized = true;
            history.generation = handle.generation();
            history.timestamp = nowNanos;
            previous = next;
        }
        context.fullscreen(output, handle)
                .colorSampler("Scene", source).colorSampler("Exposure", previous)
                .uniforms(program -> configure(program, false)).draw(false);
        return true;
    }

    private void configure(ShaderInstance program, boolean metering) {
        RenderSystem.disableBlend();
        program.safeGetUniform("Metering").set(metering ? 1 : 0);
        program.safeGetUniform("Srgb").set(encoding == Encoding.SRGB ? 1 : 0);
    }

    /** Starts a new shot for all views of this pass on the render thread. */
    public void reset() {
        RenderSystem.assertOnRenderThread();
        views.clear();
    }

    /** Releases the registration and all pooled targets of this pass on the render thread. Idempotent. */
    @Override
    public void close() {
        RenderSystem.assertOnRenderThread();
        if (closed) return;
        closed = true;
        views.clear();
        shader.close();
        PostProcessTargetPool pool = PostProcessTargetPool.getInstance();
        pool.release(first.id());
        pool.release(second.id());
        pool.release(capture.id());
    }
}

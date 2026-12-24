package cn.kycraft.lattice.rendering.models.mc.backend;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import cn.kycraft.lattice.rendering.models.mc.api.McModelAssemblies;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.GuiRenderScope;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.ModelPreviewCamera;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.WorldUiFramebuffer;
import cn.kycraft.lattice.rendering.models.mc.backend.ui.PreviewRenderBuffers;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.models.mc.scene.LayerLayout;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.LatticeModelPipelines;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL14;

import java.util.Objects;
import java.util.function.Supplier;
import cn.kycraft.lattice.Lattice;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * Client-side renderer for a model inside a Minecraft GUI. It owns a transparent offscreen canvas
 * and an input source; its frame texture is borrowed by the caller for display or processing.
 * The source can be used without mounting a model in a world scene.
 */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class GuiModelPreview implements AutoCloseable {
    private static final java.util.Set<GuiModelPreview> WORLD_PREVIEWS = new java.util.LinkedHashSet<>();
    private final MinecraftModelSource minecraftSource;
    private final WorldUiFramebuffer canvas;
    private PreviewRenderBuffers nativeBuffers;
    private volatile LayerLayout layers = LayerLayout.ASSEMBLED;
    private volatile FrameProcessor processor = frame -> frame.color();
    private String failure;
    private long resourceGeneration = -1;
    private Object boundLevel;
    private static WorldUiFramebuffer canvas(boolean sampleDepth) { return new WorldUiFramebuffer((read, draw, viewport) -> {
        com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_READ_FRAMEBUFFER, read);
        com.mojang.blaze3d.platform.GlStateManager._glBindFramebuffer(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER, draw);
        RenderSystem.viewport(viewport[0], viewport[1], viewport[2], viewport[3]);
    }, sampleDepth); }
    private volatile View view = new View(-.55f, .25f, 1, 0, 0);
    private boolean closed;
    private long renderedFrames;
    private cn.kycraft.lattice.rendering.output.FrameTexture currentFrame;
    private MinecraftModelSource.Snapshot pickFrame;
    private ModelPreviewCamera.Frame pickCamera;
    private record View(float yaw, float pitch, float zoom, float panX, float panY) {}

    /**
     * Looks up the current model publication on each draw, including after resource reloads.
     * @param model resource location of the published model asset
     * @param modelName optional submodel name in that publication
     */
    public GuiModelPreview(ResourceLocation model, @Nullable String modelName) {
        this(() -> {
            var published = LatticeModelPipelines.publishedSource(new McModelAssemblies.Reference(model, modelName));
            return published == null ? null : published.pipeline().getModel(published.key());
        });
    }

    /**
     * Wraps a model asset supplier in a private UML preview instance. The supplier lends the asset;
     * closing the preview releases its instance and render resources.
     * @param source supplier of the current model, which may be unavailable at draw time
     */
    public GuiModelPreview(Supplier<@Nullable Model> source) {
        this(new UmlPreviewSource(source), false);
    }

    /**
     * Takes ownership of a Minecraft model source and makes a sampleable depth texture available
     * to a frame processor. Pass a borrowed-source view when another object must retain ownership.
     * @param source native or composed model source to snapshot and close
     * @throws NullPointerException when the source is null
     */
    public GuiModelPreview(MinecraftModelSource source) {
        this(source, true);
    }
    private GuiModelPreview(MinecraftModelSource source, boolean sampleDepth) {
        minecraftSource = Objects.requireNonNull(source); canvas = canvas(sampleDepth);
    }
    /**
     * Selects the layout used for subsequent source snapshots.
     * @param value layer selection, axis and separation
     * @throws NullPointerException when the layout is null
     */
    public void setLayers(LayerLayout value) { layers = Objects.requireNonNull(value); }
    /**
     * Reads the current source layer selection.
     * @return layout used on the next render
     */
    public LayerLayout layers() { return layers; }
    /**
     * Reads the last recorded source or offscreen-processing diagnostic. A successfully processed
     * frame clears a previous diagnostic.
     * @return diagnostic text, or null when no failure has been recorded or the previous one was cleared
     */
    @Nullable public String failure() { return failure; }
    /**
     * Borrowed inputs to the current render-thread frame processor. The projection is the same
     * matrix used for drawing and picking; processors can copy it for their own calculations.
     * @param color current read-only color texture in framebuffer pixels
     * @param depthTexture sampleable depth texture id, or zero for a renderbuffer-backed canvas
     * @param projection orthographic projection used for the source snapshot
     */
    public record PreviewFrame(FrameTexture color, int depthTexture, Matrix4f projection) {}
    /**
     * Render-thread transformation applied after the source has drawn and before GUI composition.
     * The processor owns any targets it allocates.
     */
    @FunctionalInterface public interface FrameProcessor {
        /**
         * Produces the texture composited into the GUI. Returning the input color presents the
         * unmodified frame.
         * @param frame borrowed color, optional depth texture and projection for this render
         * @return borrowed texture with a positive texture id and exactly the input dimensions
         */
        FrameTexture process(PreviewFrame frame);
    }
    /**
     * Replaces the render-thread post-processor. It is called after the canvas render and before
     * composition; the caller retains ownership of any targets the processor creates.
     * @param value processor to use on subsequent draws
     * @throws NullPointerException when the processor is null
     */
    public void setFrameProcessor(FrameProcessor value) { processor = Objects.requireNonNull(value); }

    /**
     * Sets finite orbit angles and positive zoom and resets pan to zero. This update does not
     * issue GL calls.
     * @param yaw rotation about Y in radians
     * @param pitch rotation about X in radians
     * @param zoom finite positive magnification
     * @throws IllegalArgumentException when an angle or zoom is non-finite, or zoom is not positive
     */
    public void setView(float yaw, float pitch, float zoom) {
        setView(yaw, pitch, zoom, 0, 0);
    }

    /**
     * Sets orbit, zoom and viewport-relative pan together without issuing GL calls.
     * @param yaw finite yaw in radians
     * @param pitch finite pitch in radians
     * @param zoom finite positive magnification
     * @param panX finite horizontal pan as a fraction of viewport width, positive to the right
     * @param panY finite vertical pan as a fraction of viewport height, positive downwards
     * @throws IllegalArgumentException when any setting is non-finite or zoom is not positive
     */
    public void setView(float yaw, float pitch, float zoom, float panX, float panY) {
        if (!Float.isFinite(yaw) || !Float.isFinite(pitch) || !Float.isFinite(zoom) || zoom <= 0
                || !Float.isFinite(panX) || !Float.isFinite(panY))
            throw new IllegalArgumentException("Invalid preview rotation, zoom or pan");
        view = new View(yaw, pitch, zoom, panX, panY);
    }

    /**
     * Counts successful GUI compositions by this preview.
     * @return number of frames composited since construction
     */
    public long renderedFrames() { return renderedFrames; }
    /**
     * Reports whether this preview has been released explicitly or on a level change.
     * @return true after close
     */
    public boolean isClosed() { return closed; }
    /**
     * Reads the texture last successfully composited into the GUI. The handle is borrowed; the
     * next render, size change or close can invalidate its contents.
     * @return most recently published frame, or null before first success, after invalidation or after close
     */
    @Nullable public cn.kycraft.lattice.rendering.output.FrameTexture currentFrame() { return currentFrame; }
    /**
     * Returns the UML preview's current private model instance, when the input adapter provides one.
     * @return current instance, or null for native/composed inputs or when no UML instance is available
     */
    @Nullable public ModelInstance instance() { return minecraftSource instanceof UmlPreviewSource uml ? uml.instance() : null; }
    /**
     * Ray-picks the most recently prepared model snapshot using its own preview camera. Call on
     * the render thread with fractions measured from the top-left.
     * @param x horizontal viewport fraction in [0, 1]
     * @param y vertical viewport fraction in [0, 1]
     * @return nearest source hit, or empty outside the viewport, without a prepared frame or after close
     */
    public java.util.Optional<MinecraftModelSource.BlockHit> pick(double x, double y) {
        RenderSystem.assertOnRenderThread();
        if (closed || pickFrame == null || pickCamera == null || x < 0 || y < 0 || x > 1 || y > 1
                || !Double.isFinite(x) || !Double.isFinite(y)) return java.util.Optional.empty();
        var inverse = new Matrix4f(pickCamera.projection()).mul(pickCamera.modelView()).invert();
        var from = inverse.transformProject(new org.joml.Vector3f((float) (2 * x - 1), (float) (1 - 2 * y), -1));
        var to = inverse.transformProject(new org.joml.Vector3f((float) (2 * x - 1), (float) (1 - 2 * y), 1));
        return pickFrame.pick(new net.minecraft.world.phys.Vec3(from), new net.minecraft.world.phys.Vec3(to));
    }

    /**
     * Composites a fully opaque preview through the current GUI pose and clipping on the render
     * thread.
     * @param graphics Minecraft GUI context
     * @param x left edge in GUI coordinates
     * @param y top edge in GUI coordinates
     * @param width GUI-space width before framebuffer scaling
     * @param height GUI-space height before framebuffer scaling
     * @param partialTick interpolation fraction for sampling the source
     * @return true if this call composited a frame
     */
    public boolean render(GuiGraphics graphics, float x, float y, int width, int height, float partialTick) {
        return render(graphics, x, y, width, height, partialTick, 1);
    }

    /**
     * Snapshots the source, renders it to a framebuffer-sized canvas, then composites the chosen
     * frame into the provided GUI rectangle with premultiplied opacity. A closed preview, empty
     * rectangle, zero opacity or unavailable source produces no composition.
     * @param graphics Minecraft GUI context
     * @param x left edge in GUI coordinates
     * @param y top edge in GUI coordinates
     * @param width requested GUI-space width
     * @param height requested GUI-space height
     * @param partialTick interpolation fraction for the source
     * @param opacity finite opacity from zero through one
     * @return true after successful composition
     * @throws IllegalArgumentException when opacity is non-finite or outside [0, 1]
     */
    public boolean render(GuiGraphics graphics, float x, float y, int width, int height, float partialTick, float opacity) {
        RenderSystem.assertOnRenderThread();
        if (!Float.isFinite(opacity) || opacity < 0 || opacity > 1) throw new IllegalArgumentException("Invalid preview opacity");
        if (closed || width <= 0 || height <= 0 || opacity == 0) return false;
        return renderMinecraft(graphics, x, y, width, height, partialTick, opacity);
    }

    private boolean renderMinecraft(GuiGraphics graphics, float x, float y, int width, int height, float partialTick, float opacity) {
        var level = Minecraft.getInstance().level;
        if (boundLevel != null && boundLevel != level) { close(); return false; }
        if (level != null) { boundLevel = level; WORLD_PREVIEWS.add(this); }
        graphics.flush();
        FrameTexture frame;
        try (var scope = new GuiRenderScope()) {
            long generation = cn.kycraft.lattice.rendering.models.mc.scene.ModelPreviewResources.generation();
            if (resourceGeneration != generation) {
                if (nativeBuffers != null) nativeBuffers.close();
                nativeBuffers = null; resourceGeneration = generation;
            }
            var snapshot = minecraftSource.snapshot(layers, partialTick);
            currentFrame = null; pickFrame = null; pickCamera = null;
            if (snapshot == null) { failure = "Model source is empty or unavailable"; return false; }
            var v = view;
            var camera = ModelPreviewCamera.frame(snapshot.bounds().minimum(), snapshot.bounds().maximum(),
                    (float) width / height, v.yaw, v.pitch, v.zoom, v.panX, v.panY);
            double scale = Math.max(1, Minecraft.getInstance().getWindow().getGuiScale());
            int pixelsX = Math.toIntExact((long) Math.ceil(width * scale));
            int pixelsY = Math.toIntExact((long) Math.ceil(height * scale));
            if (nativeBuffers == null) nativeBuffers = new PreviewRenderBuffers();
            frame = canvas.render(pixelsX, pixelsY, () -> {
                nativeBuffers.begin(org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL30.GL_DRAW_FRAMEBUFFER_BINDING), pixelsX, pixelsY);
                RenderSystem.setProjectionMatrix(camera.projection(), VertexSorting.DISTANCE_TO_ORIGIN);
                var modelView = RenderSystem.getModelViewStack();
                modelView.pushMatrix().identity(); RenderSystem.applyModelViewMatrix();
                try {
                    RenderSystem.disableScissor(); RenderSystem.enableDepthTest(); RenderSystem.depthFunc(GL11.GL_LEQUAL);
                    RenderSystem.depthMask(true); RenderSystem.colorMask(true, true, true, true);
                    RenderSystem.setShaderColor(1, 1, 1, 1);
                    RenderSystem.setShaderFogStart(Float.MAX_VALUE); RenderSystem.setShaderFogEnd(Float.MAX_VALUE);
                    Minecraft.getInstance().gameRenderer.lightTexture().turnOnLightLayer();
                    var pose = new PoseStack(); pose.mulPose(camera.modelView());
                    snapshot.render(new MinecraftModelSource.Context(pose, nativeBuffers, camera.projection(), partialTick, LightTexture.FULL_BRIGHT));
                } finally {
                    try { nativeBuffers.flush(); }
                    finally { modelView.popMatrix(); RenderSystem.applyModelViewMatrix(); }
                }
            });
            frame = Objects.requireNonNull(processor.process(new PreviewFrame(frame, canvas.depthTextureId(), camera.projection())), "Processed preview frame");
            if (frame.width() != pixelsX || frame.height() != pixelsY || frame.textureId() <= 0)
                throw new IllegalArgumentException("Post-process output must match preview dimensions");
            pickFrame = snapshot; pickCamera = camera;
            failure = null;
        } catch (RuntimeException error) {
            currentFrame = null; failure = error.getClass().getSimpleName() + ": " + error.getMessage(); return false;
        }
        try (var scope = new GuiRenderScope()) {
            RenderSystem.setShader(GameRenderer::getPositionTexColorShader);
            RenderSystem.setShaderTexture(0, frame.textureId()); RenderSystem.setShaderColor(1, 1, 1, 1);
            RenderSystem.enableBlend(); RenderSystem.blendEquation(GL14.GL_FUNC_ADD);
            RenderSystem.blendFuncSeparate(GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA, GL11.GL_ONE, GL11.GL_ONE_MINUS_SRC_ALPHA);
            RenderSystem.disableCull(); RenderSystem.disableDepthTest(); RenderSystem.depthMask(false);
            var buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX_COLOR);
            var pose = graphics.pose().last().pose();
            buffer.addVertex(pose, x, y, 0).setUv(0, 1).setColor(opacity, opacity, opacity, opacity);
            buffer.addVertex(pose, x, y + height, 0).setUv(0, 0).setColor(opacity, opacity, opacity, opacity);
            buffer.addVertex(pose, x + width, y + height, 0).setUv(1, 0).setColor(opacity, opacity, opacity, opacity);
            buffer.addVertex(pose, x + width, y, 0).setUv(1, 1).setColor(opacity, opacity, opacity, opacity);
            BufferUploader.drawWithShader(buffer.buildOrThrow());
        }
        currentFrame = frame; renderedFrames++; return true;
    }

    /**
     * On the render thread, invalidates the frame and pick state and releases the source, render
     * buffers and canvas. Repeated calls leave an already closed preview unchanged.
     */
    @Override public void close() {
        RenderSystem.assertOnRenderThread();
        if (closed) return;
        closed = true; currentFrame = null; pickFrame = null; pickCamera = null; WORLD_PREVIEWS.remove(this); boundLevel = null;
        try { minecraftSource.close(); }
        finally { try { if (nativeBuffers != null) nativeBuffers.close(); } finally { canvas.close(); } }
    }
    /**
     * Closes previews bound to a client level that is no longer Minecraft's current level.
     * @param event client post-tick notification
     */
    @SubscribeEvent public static void worldChanged(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        for (GuiModelPreview preview : java.util.List.copyOf(WORLD_PREVIEWS)) if (preview.boundLevel != level) preview.close();
    }
}

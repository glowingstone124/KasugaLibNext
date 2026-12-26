package cn.kycraft.lattice.rendering.models.mc.backend;

import com.mojang.blaze3d.vertex.*;
import cn.kycraft.lattice.rendering.models.mc.backend.context.CpuSkinningContext;
import cn.kycraft.lattice.rendering.models.mc.backend.context.GLContext;
import cn.kycraft.lattice.rendering.models.mc.backend.context.IrisGpuSkinningContext;
import cn.kycraft.lattice.rendering.models.mc.backend.context.VanillaGpuSkinningContext;
import cn.kycraft.lattice.rendering.models.mc.backend.data_type.LatticeShaderInstance;
import cn.kycraft.lattice.rendering.models.mc.backend.transform.BoneTransformTBO;
import cn.kycraft.lattice.rendering.models.mc.backend.transform.TransformFeedbackProgram;
import cn.kycraft.lattice.rendering.models.mc.backend.vbuffer.IVertexBuffer;
import cn.kycraft.lattice.rendering.models.mc.backend.vbuffer.VanillaVertexBuffer;
import cn.kycraft.lattice.rendering.models.mc.compat.iris.IrisCompat;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.backend.DepthBias;
import cn.kycraft.lattice.rendering.models.uml.backend.gpu.PolygonOffsetScope;
import lombok.Getter;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.Arrays;
import java.util.BitSet;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;

/** GPU resources for one model, split into independently stateful alpha passes. */
public class BackendInstance implements AutoCloseable {

    /** Vertex format used by the vanilla rendering path. */
    public static final VertexFormat VANILLA_FORMAT = RenderState.UML_VERTEX_FORMAT;
    /** Vertex format used by the Iris rendering path. */
    public static final VertexFormat IRIS_FORMAT = DefaultVertexFormat.NEW_ENTITY;

    /** Resource location of the transform-feedback skinning program. */
    public static final ResourceLocation SKINNING_PROGRAM_LOCATION =
            ResourceLocation.parse("lattice:shaders/ksg_skinning.transform.glsl");

    @Getter
    private final ModelInstance model;

    private final ExecutorService executor;
    private final boolean cpuSkinning;
    private final boolean nativeOnly;
    private Mesh[] renderMeshes;
    private boolean closed;
    private int light = LightTexture.FULL_BRIGHT;
    private int overlay = OverlayTexture.NO_OVERLAY;
    private float brightness = 1f;
    private EnumMap<ModelRenderPass, RenderPart> parts = new EnumMap<>(ModelRenderPass.class);
    @Nullable
    private final BoneTransformTBO tbo;
    private final Matrix4f matrixCache = new Matrix4f();
    private Object renderFrameToken;
    @Nullable
    private ModelLighting lighting;

    void setLighting(ModelLighting lighting) {
        this.lighting = Objects.requireNonNull(lighting, "lighting");
    }

    ModelLighting lighting() {
        return lighting != null ? lighting : ModelLighting.world(model.getLightingMode(), null);
    }

    void renderInFrame(Object token) { renderFrameToken = token; }

    /**
     * An already evaluated, single-pass stock asset cannot contribute to this pass.
     * Never advance procedural updates or rebuild geometry on the early path.
     */
    boolean skipPreparedEmptyPass(ModelRenderPass pass, Object frameToken) {
        if (parts.size() != 1 || parts.containsKey(pass)
                || !model.isPreparedForRenderFrame(frameToken)
                || renderMeshes != model.getSkeletonInstance().getRenderMeshes()) {
            return false;
        }
        renderInFrame(frameToken);
        return true;
    }

    private void prepareModel() {
        if (renderFrameToken == null) {
            if (model.checkForUpdate()) model.update();
        } else {
            model.prepareRenderFrame(renderFrameToken);
        }
        refreshRenderParts();
    }

    /**
     * Creates GPU resources for a model instance.
     *
     * @param instance model instance whose geometry is rendered
     * @param executor executor used by asynchronous vertex-buffer uploads
     * @param cpuSkinning whether skinning should be evaluated on the CPU
     */
    public BackendInstance(ModelInstance instance, ExecutorService executor, boolean cpuSkinning) {
        this(instance, executor, cpuSkinning, false);
    }

    /** UI previews use the native material shader independently of world shader-pack passes. */
    BackendInstance(ModelInstance instance, ExecutorService executor, boolean cpuSkinning, boolean nativeOnly) {
        this.model = instance;
        this.executor = executor;
        this.cpuSkinning = cpuSkinning;
        this.nativeOnly = nativeOnly;

        // Direct factory/preview callers may bypass Backend.add. A transform-only rig must
        // never allocate even a bone TBO, regardless of the route used to construct this object.
        if (!instance.getModel().isRenderable()) {
            this.tbo = null;
            return;
        }

        this.tbo = cpuSkinning ? null : new BoneTransformTBO(instance.getSkeletonInstance());
        try {
            refreshRenderParts();
        } catch (RuntimeException | Error failure) {
            try {
                close();
            } catch (Exception cleanup) {
                failure.addSuppressed(cleanup);
            }
            throw failure;
        }
    }

    private void refreshRenderParts() {
        if (closed || !model.getModel().isRenderable()) return;
        Mesh[] meshes = model.getSkeletonInstance().getRenderMeshes();
        if (renderMeshes == meshes) return;
        if (Arrays.equals(renderMeshes, meshes)) {
            renderMeshes = meshes;
            return;
        }

        Map<VertexFormatElement, Integer> offsets = FlatModelData.genVertexFormat(RenderState.UML_VERTEX_FORMAT);
        EnumMap<ModelRenderPass, RenderPart> next = new EnumMap<>(ModelRenderPass.class);
        try {
            for (ModelRenderPass pass : ModelRenderPass.values()) {
                FlatModelData data = new FlatModelData(model, RenderState.UML_VERTEX_FORMAT.getVertexSize(),
                        offsets, null, brightness, true, cpuSkinning, overlay, light, pass);
                if (data.getVertexCount() == 0) {
                    data.close();
                    continue;
                }
                try {
                    next.put(pass, new RenderPart(data, offsets));
                } catch (RuntimeException | Error failure) {
                    try {
                        data.close();
                    } catch (Exception cleanup) {
                        failure.addSuppressed(cleanup);
                    }
                    throw failure;
                }
            }
        } catch (Exception | Error failure) {
            try {
                closeParts(next);
            } catch (Exception cleanup) {
                failure.addSuppressed(cleanup);
            }
            if (failure instanceof Error error) throw error;
            if (failure instanceof RuntimeException exception) throw exception;
            throw new IllegalStateException("Could not rebuild model render geometry", failure);
        }
        EnumMap<ModelRenderPass, RenderPart> previous = parts;
        parts = next;
        renderMeshes = meshes;
        try {
            closeParts(previous);
        } catch (Exception failure) {
            throw new IllegalStateException("Could not release previous model render geometry", failure);
        }
    }

    /**
     * Reports whether the model has geometry for a render pass.
     *
     * @param pass render pass to inspect
     * @return {@code true} when the pass has render data
     */
    public boolean hasPass(ModelRenderPass pass) {
        refreshRenderParts();
        return parts.containsKey(pass);
    }

    private static boolean emissiveLogged;

    /** Whether this pass contains a material whose texture requests emission (bbmodel emissive). */
    public boolean hasEmissive(ModelRenderPass pass) {
        refreshRenderParts();
        RenderPart part = parts.get(pass);
        return part != null && part.data.isHasEmissive();
    }

    /**
     * Draws the Iris additive emission overlay with the same prepared geometry and skinning as the
     * base pass. The Iris shader-pack program for {@code entity_translucent_emissive} supplies the
     * glow; the emissive atlas shares the albedo atlas layout so baked UVs map one-to-one.
     */
    void drawIrisEmissiveOverlay(ModelRenderPass pass, PoseStack.Pose pose,
                                 Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        RenderPart part = parts.get(pass);
        RenderType emissiveType = RenderState.getIrisEmissiveRenderType();
        if (part == null || emissiveType == null || !part.data.isHasEmissive()
                || part.irisBuffer == null || !isIrisEnabled()) {
            return;
        }
        if (!emissiveLogged) {
            emissiveLogged = true;
            com.mojang.logging.LogUtils.getLogger().info(
                    "Lattice Iris emissive overlay active for pass {}", pass);
        }
        IVertexBuffer buffer = part.irisBuffer;
        GLContext context = part.contextFor(buffer);
        context.dispatchSkinning(part.data.getVertexCount());
        ShaderInstance shader = null;
        try {
            Matrix4f matrix = matrixCache.set(modelViewMatrix).mul(pose.pose());
            shader = context.enter(emissiveType, part.data.getMcMeshMode(),
                    matrix, projectionMatrix, null).get();
            try (var ignored = PolygonOffsetScope.apply(model.getDepthBias())) {
                buffer.getVertexBuffer().draw();
            } finally {
                buffer.markSubmitted();
                if (tbo != null) tbo.markSubmitted();
            }
        } finally {
            context.exit(shader, emissiveType);
        }
    }

    /**
     * Returns the flattened vertex data for a render pass.
     *
     * @param pass render pass to inspect
     * @return flattened data, or {@code null} when the pass has no geometry
     */
    @Nullable
    public FlatModelData getData(ModelRenderPass pass) {
        RenderPart part = parts.get(pass);
        return part == null ? null : part.data;
    }

    /**
     * Returns the first available flattened model payload.
     *
     * @return first available pass data, or {@code null} when the model has no geometry
     */
    @Nullable
    public FlatModelData getData() {
        for (ModelRenderPass pass : ModelRenderPass.values()) {
            FlatModelData data = getData(pass);
            if (data != null) return data;
        }
        return null;
    }

    /**
     * Returns the Minecraft mesh mode for a render pass.
     *
     * @param pass render pass to inspect
     * @return mesh mode, defaulting to quads when the pass has no geometry
     */
    public VertexFormat.Mode getMeshMode(ModelRenderPass pass) {
        FlatModelData data = getData(pass);
        return data == null ? VertexFormat.Mode.QUADS : data.getMcMeshMode();
    }

    /**
     * Returns the mesh mode for the first available pass.
     *
     * @return first available mesh mode, defaulting to quads when the model has no geometry
     */
    public VertexFormat.Mode getMeshMode() {
        FlatModelData data = getData();
        return data == null ? VertexFormat.Mode.QUADS : data.getMcMeshMode();
    }

    /**
     * Updates packed light, overlay, and brightness values used by all render passes.
     *
     * @param light packed block and sky light value
     * @param overlay packed overlay texture value
     * @param brightness model brightness multiplier
     */
    public void updateLightData(int light, int overlay, float brightness) {
        this.light = light;
        this.overlay = overlay;
        this.brightness = brightness;
        for (RenderPart part : parts.values()) {
            part.data.setLight(light);
            part.data.setOverlay(overlay);
            part.data.setBrightness(brightness);
        }
    }

    boolean prepareForGlobalBatch(ModelRenderPass pass, boolean updatePackedLighting) {
        prepareModel();
        RenderPart part = parts.get(pass);
        if (part == null) return false;
        part.data.updateModel(false, updatePackedLighting);
        if (tbo != null) tbo.updateForVersion();
        part.vanillaCurrent = false;
        part.irisCurrent = false;
        return true;
    }

    boolean usesCpuSkinning() {
        return cpuSkinning;
    }

    @Nullable
    BoneTransformTBO getBoneTransformTBO() {
        return tbo;
    }

    void clearBatchDirtyVertices(ModelRenderPass pass) {
        FlatModelData data = getData(pass);
        if (data != null) data.getDirtyVertices().clear();
    }

    /**
     * Prepares and draws a render pass with the default transparency mode.
     *
     * @param pass render pass to draw
     * @param pose current pose-stack pose
     * @param renderType Minecraft render type
     * @param modelViewMatrix model-view matrix
     * @param projectionMatrix projection matrix
     * @param emissiveStrength emissive strength passed to the shader
     * @param ambientLightEnhancement ambient-light enhancement passed to the shader
     */
    protected void drawBuffer(ModelRenderPass pass, PoseStack.Pose pose, RenderType renderType,
                              Matrix4f modelViewMatrix, Matrix4f projectionMatrix,
                              float emissiveStrength, float ambientLightEnhancement) {
        drawBuffer(pass, pose, renderType, modelViewMatrix, projectionMatrix,
                emissiveStrength, ambientLightEnhancement, 0);
    }

    /**
     * Prepares and draws a render pass with an explicit transparency mode.
     *
     * @param pass render pass to draw
     * @param pose current pose-stack pose
     * @param renderType Minecraft render type
     * @param modelViewMatrix model-view matrix
     * @param projectionMatrix projection matrix
     * @param emissiveStrength emissive strength passed to the shader
     * @param ambientLightEnhancement ambient-light enhancement passed to the shader
     * @param oitMode order-independent transparency mode
     */
    protected void drawBuffer(ModelRenderPass pass, PoseStack.Pose pose, RenderType renderType,
                              Matrix4f modelViewMatrix, Matrix4f projectionMatrix,
                              float emissiveStrength, float ambientLightEnhancement,
                              int oitMode) {
        if (!prepareDraw(pass, renderType)) return;
        drawPreparedBuffer(pass, pose, renderType, modelViewMatrix, projectionMatrix,
                emissiveStrength, ambientLightEnhancement, oitMode);
    }

    /** Upload once before replaying immutable geometry through the peel layers. */
    boolean prepareDraw(ModelRenderPass pass, RenderType renderType) {
        prepareModel();
        RenderPart part = parts.get(pass);
        if (part == null) return false;
        IVertexBuffer buffer = part.bufferFor(renderType);
        boolean uniformLighting = buffer == part.vanillaBuffer && RenderState.usesUniformLighting(renderType);
        part.data.updateForDraw(uniformLighting);
        if (tbo != null) tbo.updateForVersion();
        part.upload(buffer);
        part.contextFor(buffer).dispatchSkinning(part.data.getVertexCount());
        return true;
    }

    void drawPreparedBuffer(ModelRenderPass pass, PoseStack.Pose pose, RenderType renderType,
                            Matrix4f modelViewMatrix, Matrix4f projectionMatrix,
                            float emissiveStrength, float ambientLightEnhancement, int oitMode) {
        drawPreparedBuffer(pass, pose, renderType, modelViewMatrix, projectionMatrix,
                emissiveStrength, ambientLightEnhancement, oitMode, model.getDepthBias());
    }

    void drawPreparedBuffer(ModelRenderPass pass, PoseStack.Pose pose, RenderType renderType,
                            Matrix4f modelViewMatrix, Matrix4f projectionMatrix,
                            float emissiveStrength, float ambientLightEnhancement, int oitMode,
                            DepthBias depthBias) {
        RenderPart part = parts.get(pass);
        if (part == null) return;

        IVertexBuffer buffer = part.bufferFor(renderType);
        GLContext context = part.contextFor(buffer);

        ShaderInstance shader = null;
        try {
            if (buffer == part.irisBuffer) {
                modelViewMatrix = matrixCache.set(modelViewMatrix).mul(pose.pose());
            }
            shader = context.enter(renderType, part.data.getMcMeshMode(),
                    modelViewMatrix, projectionMatrix,
                    s -> setupShader(s, pose, emissiveStrength, ambientLightEnhancement, pass, oitMode)
            ).get();
            // Iris shader programs bind their own gbuffer and may apply pack-
            // supplied blend overrides in ShaderInstance.apply(). OIT must
            // reclaim its attachment after that point and immediately before
            // the draw call.
            OitRenderer.rebindAfterShaderApply(oitMode);
            // Every context's enter() sets default/custom uniforms, applies
            // the shader and binds the VAO (including Iris' skinned attributes).
            // Reapplying here repeats that work and can undo the OIT rebind.
            // Apply after shader setup (including Iris overrides), then restore before
            // clearRenderState. Every replay of prepared transparency uses the same policy.
            try (var ignored = PolygonOffsetScope.apply(depthBias)) {
                buffer.getVertexBuffer().draw();
            }
            finally {
                buffer.markSubmitted();
                if (tbo != null) tbo.markSubmitted();
            }
        } finally {
            context.exit(shader, renderType);
        }
    }

    /**
     * Reports whether Iris is present on the current runtime class path.
     *
     * @return {@code true} when Iris compatibility is available
     */
    public static boolean isIrisInstalled() {
        return IrisCompat.isIrisPresent();
    }

    /**
     * Reports whether Iris model rendering is active.
     *
     * @return {@code true} when an Iris shader pack and model-rendering support are active
     */
    public static boolean isIrisEnabled() {
        return IrisCompat.isUsingShaderPack() && IrisCompat.supportsModelRendering();
    }

    /**
     * Returns the vertex format for the currently active rendering path.
     *
     * @return active vanilla or Iris vertex format
     */
    public static VertexFormat getFormat() {
        return getFormat(isIrisEnabled());
    }

    /**
     * Returns the vertex format for a requested rendering path.
     *
     * @param iris whether to use the Iris-compatible format
     * @return selected vertex format
     */
    public static VertexFormat getFormat(boolean iris) {
        return iris ? IrisCompat.getIrisFormat(IRIS_FORMAT, iris) : VANILLA_FORMAT;
    }

    /**
     * Sets model uniforms for an opaque pass using the model's ambient-light setting.
     *
     * @param shader shader receiving the model uniforms
     * @param pose current pose-stack pose
     * @param emissiveStrength emissive strength passed to the shader
     */
    public void setupShader(ShaderInstance shader, PoseStack.Pose pose, float emissiveStrength) {
        setupShader(shader, pose, emissiveStrength, model.getAmbientLightEnhancement(),
                ModelRenderPass.OPAQUE);
    }

    /**
     * Sets model uniforms for an opaque pass.
     *
     * @param shader shader receiving the model uniforms
     * @param pose current pose-stack pose
     * @param emissiveStrength emissive strength passed to the shader
     * @param ambientLightEnhancement ambient-light enhancement passed to the shader
     */
    public void setupShader(ShaderInstance shader, PoseStack.Pose pose, float emissiveStrength,
                            float ambientLightEnhancement) {
        setupShader(shader, pose, emissiveStrength, ambientLightEnhancement,
                ModelRenderPass.OPAQUE);
    }

    /**
     * Sets model uniforms for a render pass.
     *
     * @param shader shader receiving the model uniforms
     * @param pose current pose-stack pose
     * @param emissiveStrength emissive strength passed to the shader
     * @param ambientLightEnhancement ambient-light enhancement passed to the shader
     * @param pass render pass whose data and alpha mode are used
     */
    public void setupShader(ShaderInstance shader, PoseStack.Pose pose, float emissiveStrength,
                            float ambientLightEnhancement, ModelRenderPass pass) {
        setupShader(shader, pose, emissiveStrength, ambientLightEnhancement, pass, 0);
    }

    /**
     * Sets model uniforms for a render pass and order-independent transparency mode.
     *
     * @param shader shader receiving the model uniforms
     * @param pose current pose-stack pose
     * @param emissiveStrength emissive strength passed to the shader
     * @param ambientLightEnhancement ambient-light enhancement passed to the shader
     * @param pass render pass whose data and alpha mode are used
     * @param oitMode order-independent transparency mode
     */
    public void setupShader(ShaderInstance shader, PoseStack.Pose pose, float emissiveStrength,
                            float ambientLightEnhancement, ModelRenderPass pass, int oitMode) {
        if (!(shader instanceof LatticeShaderInstance latticeShader)) return;
        FlatModelData data = getData(pass);
        if (data == null) return;
        latticeShader.setCurrentPose(pose);
        latticeShader.setEmissiveStrength(emissiveStrength);
        latticeShader.setAmbientLightEnhancement(ambientLightEnhancement);
        latticeShader.setLighting(lighting());
        latticeShader.setLightData(data.getLightmap(), data.getOverlay());
        latticeShader.setAlphaMode(pass.shaderAlphaMode());
        latticeShader.setOitMode(oitMode);
        latticeShader.setGpuSkinningState(!cpuSkinning, tbo != null ? tbo.getTextureId() : 0);
    }

    /**
     * Releases all GPU resources owned by this instance.
     *
     * @throws Exception when a resource cannot be released
     */
    @Override
    public void close() throws Exception {
        if (closed) return;
        closed = true;
        Exception failure = null;
        try {
            closeParts(parts);
        } catch (Exception exception) {
            failure = exception;
        }
        if (tbo != null) {
            try {
                tbo.close();
            } catch (Exception exception) {
                if (failure == null) failure = exception;
                else failure.addSuppressed(exception);
            }
        }
        if (failure != null) throw failure;
    }

    private static void closeParts(Map<ModelRenderPass, RenderPart> parts) throws Exception {
        Exception failure = null;
        for (RenderPart part : parts.values()) {
            try {
                part.close();
            } catch (Exception exception) {
                failure = failure == null ? exception : failure;
            }
        }
        parts.clear();
        if (failure != null) throw failure;
    }

    private final class RenderPart implements AutoCloseable {
        private final FlatModelData data;
        private boolean vanillaCurrent;
        private boolean irisCurrent;
        private final VanillaVertexBuffer vanillaBuffer;
        private final GLContext vanillaContext;
        @Nullable
        private final IVertexBuffer irisBuffer;
        @Nullable
        private final GLContext irisContext;
        @Nullable
        private final TransformFeedbackProgram program;

        private RenderPart(FlatModelData data, Map<VertexFormatElement, Integer> bufOffsets) {
            this.data = data;
            vanillaBuffer = new VanillaVertexBuffer(data, getFormat(false), 64);
            vanillaContext = cpuSkinning ? new CpuSkinningContext(vanillaBuffer::getVertexBuffer, null)
                    : new VanillaGpuSkinningContext(tbo, vanillaBuffer::getVertexBuffer, null);
            if (nativeOnly || !IrisCompat.supportsModelRendering()) {
                program = null;
                irisBuffer = null;
                irisContext = null;
                return;
            }
            irisBuffer = IrisCompat.createVertexBuffer(data, getFormat(true), 10000, 64, executor);
            program = cpuSkinning ? null : new TransformFeedbackProgram(SKINNING_PROGRAM_LOCATION,
                    data::getBuffer, bufOffsets, data.getVertexSize(), data::getSkinningSourceVersion);
            irisContext = cpuSkinning ? new CpuSkinningContext(irisBuffer::getVertexBuffer, null)
                    : new IrisGpuSkinningContext(getFormat(true), irisBuffer::getVertexBuffer, null, tbo, program);
        }

        // The light's depth program always consumes the native layout, even when the
        // same model is drawn into an Iris gbuffer in the very same frame.
        private IVertexBuffer bufferFor(RenderType type) {
            return type.format() != VANILLA_FORMAT && irisBuffer != null && isIrisEnabled() ? irisBuffer : vanillaBuffer;
        }

        private GLContext contextFor(IVertexBuffer buffer) {
            return irisContext != null && buffer == irisBuffer ? irisContext : vanillaContext;
        }

        private void upload(IVertexBuffer buffer) {
            BitSet dirty = data.getDirtyVertices();
            // A change consumed by one layout still needs uploading to the other.
            boolean vanilla = buffer == vanillaBuffer;
            buffer.updateGpuBuffer(dirty, vanilla ? !vanillaCurrent : !irisCurrent);
            if (!dirty.isEmpty()) {
                vanillaCurrent = false;
                irisCurrent = false;
                dirty.clear();
            }
            if (vanilla) vanillaCurrent = true;
            else irisCurrent = true;
        }

        @Override
        public void close() throws Exception {
            Exception failure = null;
            try {
                data.close();
            } catch (Exception exception) {
                failure = exception;
            }
            try {
                vanillaBuffer.close();
            } catch (Exception exception) {
                failure = failure == null ? exception : failure;
            }
            if (irisBuffer != null) {
                try {
                    irisBuffer.close();
                } catch (Exception exception) {
                    failure = failure == null ? exception : failure;
                }
            }
            if (program != null) {
                try {
                    program.close();
                } catch (Exception exception) {
                    failure = failure == null ? exception : failure;
                }
            }
            if (failure != null) throw failure;
        }
    }
}

package cn.kycraft.lattice.rendering.models.mc.backend.context;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.kycraft.lattice.mixins.client.AccessorVertexBuffer;
import cn.kycraft.lattice.rendering.models.mc.backend.transform.BoneTransformTBO;
import cn.kycraft.lattice.rendering.models.mc.backend.transform.TransformFeedbackProgram;
import lombok.Getter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.opengl.*;

import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

public class IrisGpuSkinningContext implements GLContext {

    private VertexBuffer currentBuffer;

    @Getter
    private final Supplier<VertexBuffer> bufferSupplier;

    @Getter
    @Nullable
    private final Consumer<ShaderInstance> beforeShaderApply;

    @Getter
    private final BoneTransformTBO boneTransformTBO;

    @Getter
    private final TransformFeedbackProgram program;

    private final IrisSkinningAttributes attributes = new IrisSkinningAttributes();

    @Getter
    private final VertexFormat format;

    public IrisGpuSkinningContext(@NotNull VertexFormat format,
                                  @NotNull Supplier<VertexBuffer> bufferSupplier,
                                  @Nullable Consumer<ShaderInstance> beforeShaderApply,
                                  BoneTransformTBO boneTransformTBO,
                                  TransformFeedbackProgram program) {
        this.boneTransformTBO = boneTransformTBO;
        this.bufferSupplier = bufferSupplier;
        this.beforeShaderApply = beforeShaderApply;
        this.program = program;
        this.format = format;
        currentBuffer = null;
    }

    public int getBoneTransformTextureId() {
        return boneTransformTBO.getTextureId();
    }

    @Override
    public Supplier<ShaderInstance> enter(RenderType renderType, VertexFormat.Mode mode, Matrix4f modelViewMatrix, Matrix4f projectionMatrix, Consumer<ShaderInstance> beforeShaderApply) {
        renderType.setupRenderState();
        BufferUploader.reset();

        VertexBuffer irisBuffer = bufferSupplier.get();
        Objects.requireNonNull(irisBuffer);
        irisBuffer.bind();
        currentBuffer = irisBuffer;

        ShaderInstance currentShader = RenderSystem.getShader();
        setupShaderState(currentShader, mode, beforeShaderApply, modelViewMatrix, projectionMatrix,
                Minecraft.getInstance().getWindow());
        attributes.bind(currentShader.getId(), program.getOutputBufferId());
        return () -> currentShader;
    }

    public void dispatchSkinning(int numVertices) {
        if (program == null || !program.isValid()) return;
        long sourceVersion = program.readSourceVersion();
        long skeletonVersion = boneTransformTBO.getSkeletonVersion();
        if (!program.needsDispatch(sourceVersion, skeletonVersion, numVertices)) return;

        RenderSystem.assertOnRenderThread();
        // Reuse a valid prior output only when every input to the transform-feedback
        // program is identical: same program/output/source/vertex count and a
        // bit-identical CPU bone palette. No GL state is read or changed here.
        var palette = boneTransformTBO.isValid() ? boneTransformTBO.getUploadCache() : null;
        if (program.tryReuseSkinning(sourceVersion, skeletonVersion, numVertices, palette)) return;

        // The old output can no longer be trusted (different inputs, output reset or
        // a previous failed attempt). Only a successfully completed dispatch publishes.
        program.invalidateResult();
        program.ensureSkinningObjects(numVertices);
        program.uploadSkinningSourceIfNeeded(sourceVersion);
        int sourceVao = program.getSourceVaoId();
        if (sourceVao == 0 || program.getOutputBufferId() == 0) return;
        if (!program.isValid()) return;

        int previousVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
        int previousProgram = GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM);
        int previousArrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
        int previousActiveTexture = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        RenderSystem.activeTexture(GL13.GL_TEXTURE7);
        int previousTextureBinding = GL11.glGetInteger(GL31.GL_TEXTURE_BINDING_BUFFER);
        boolean previousRasterDiscard = GL11.glGetBoolean(GL30.GL_RASTERIZER_DISCARD);
        int previousFeedbackBuffer = GL30.glGetIntegeri(GL30.GL_TRANSFORM_FEEDBACK_BUFFER_BINDING, 0);
        int previousGenericFeedback = GL11.glGetInteger(GL30.GL_TRANSFORM_FEEDBACK_BUFFER_BINDING);

        boolean dispatched = false;
        try {
            program.bind(GL13.GL_TEXTURE7, getBoneTransformTextureId());

            GL30.glBindVertexArray(sourceVao);
            GL30.glBindBufferBase(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, program.getOutputBufferId());
            GL11.glEnable(GL30.GL_RASTERIZER_DISCARD);
            GL30.glBeginTransformFeedback(GL11.GL_POINTS);
            program.markSourceSubmitted();
            boneTransformTBO.markSubmitted();
            GL11.glDrawArrays(GL11.GL_POINTS, 0, numVertices);
            GL30.glEndTransformFeedback();
            dispatched = true;
        } finally {
            GL30.glBindBufferBase(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, 0, previousFeedbackBuffer);
            GL15.glBindBuffer(GL30.GL_TRANSFORM_FEEDBACK_BUFFER, previousGenericFeedback);
            GL30.glBindVertexArray(previousVao);
            RenderSystem.activeTexture(GL13.GL_TEXTURE7);
            GL11.glBindTexture(GL31.GL_TEXTURE_BUFFER, previousTextureBinding);
            RenderSystem.activeTexture(previousActiveTexture);
            GlStateManager._glBindBuffer(GL30.GL_ARRAY_BUFFER, previousArrayBuffer);
            program.unbind(previousProgram);
            if (previousRasterDiscard) {
                GL11.glEnable(GL30.GL_RASTERIZER_DISCARD);
            } else {
                GL11.glDisable(GL30.GL_RASTERIZER_DISCARD);
            }
        }
        if (dispatched) {
            program.publishSuccessfulDispatch(sourceVersion, skeletonVersion, numVertices, palette);
        }
    }

    @Override
    public void exit(ShaderInstance shader, RenderType renderType) {
        try {
            if (currentBuffer != null) {
                attributes.restore(((AccessorVertexBuffer) currentBuffer).getVertexBufferId(), format);
                currentBuffer = null;
            }
            VertexBuffer.unbind();
            BufferUploader.reset();
            renderType.clearRenderState();
        } finally {
            if (shader != null) shader.clear();
        }
    }

    public int getOverriddenPositionLocation() {
        return attributes.position();
    }

    @Override
    public boolean isGpuSkinning() {
        return true;
    }
}

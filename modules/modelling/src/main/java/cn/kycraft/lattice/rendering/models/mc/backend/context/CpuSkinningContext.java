package cn.kycraft.lattice.rendering.models.mc.backend.context;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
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

/**
 * OpenGL context used when vertex skinning is performed on the CPU.
 *
 * <p>The context prepares the render state and vertex buffer needed by the
 * CPU-skinned draw path. GPU dispatch is intentionally not required for this
 * implementation.</p>
 */
public class CpuSkinningContext implements GLContext {

    private boolean previousRasterizerDiscard;

    @Getter
    private final Supplier<VertexBuffer> bufferSupplier;

    @Getter
    @Nullable
    private final Consumer<ShaderInstance> beforeShaderApply;

    /**
     * Creates a CPU skinning context.
     *
     * @param bufferSupplier supplies the vertex buffer used by the draw path
     * @param beforeShaderApply optional callback invoked before shader uniforms are applied
     */
    public CpuSkinningContext(@NotNull Supplier<VertexBuffer> bufferSupplier,
                              @Nullable Consumer<ShaderInstance> beforeShaderApply) {
        this.bufferSupplier = bufferSupplier;
        this.beforeShaderApply = beforeShaderApply;
    }

    @Override
    public Supplier<ShaderInstance> enter(RenderType renderType, VertexFormat.Mode mode, Matrix4f modelViewMatrix, Matrix4f projectionMatrix,
                      Consumer<ShaderInstance> beforeShaderApply) {
        previousRasterizerDiscard = GL11.glGetBoolean(GL30.GL_RASTERIZER_DISCARD);
        BufferUploader.reset();

        renderType.setupRenderState();
        ShaderInstance shader = RenderSystem.getShader();
        setupShaderState(shader, mode, beforeShaderApply, modelViewMatrix, projectionMatrix,
                Minecraft.getInstance().getWindow());

        VertexBuffer buffer = bufferSupplier.get();
        Objects.requireNonNull(buffer);
        buffer.bind();

        if (previousRasterizerDiscard) {
            GL11.glDisable(GL30.GL_RASTERIZER_DISCARD);
        }
        return () -> shader;
    }

    @Override
    public void exit(ShaderInstance shader, RenderType renderType) {
        try {
            VertexBuffer.unbind();
            BufferUploader.reset();
            renderType.clearRenderState();

            if (previousRasterizerDiscard) {
                GL11.glEnable(GL30.GL_RASTERIZER_DISCARD);
            } else {
                GL11.glDisable(GL30.GL_RASTERIZER_DISCARD);
            }
        } finally {
            if (shader != null) shader.clear();
        }
    }

    @Override
    public boolean isGpuSkinning() {
        return false;
    }

    @Override
    public void dispatchSkinning(int numVertices) {
        // CPU skinning has already completed before this context is entered.
    }
}

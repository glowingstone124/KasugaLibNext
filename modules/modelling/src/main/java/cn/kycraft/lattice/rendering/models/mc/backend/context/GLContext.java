package cn.kycraft.lattice.rendering.models.mc.backend.context;

import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Encapsulates the OpenGL state required by a model rendering backend.
 */
public interface GLContext {

    /**
     * Enters the context and prepares the supplied render type for drawing.
     *
     * @param renderType render type whose state should be configured
     * @param mode vertex mode used by the draw
     * @param modelViewMatrix model-view transform for the draw
     * @param projectionMatrix projection transform for the draw
     * @param beforeShaderApply optional callback invoked before shader uniforms are applied
     * @return supplier for the shader selected by the context
     */
    Supplier<ShaderInstance> enter(RenderType renderType,
                   VertexFormat.Mode mode, Matrix4f modelViewMatrix,
                   Matrix4f projectionMatrix,
                   Consumer<ShaderInstance> beforeShaderApply);

    /**
     * Restores the state changed when entering the context.
     *
     * @param shader shader returned by {@link #enter(RenderType, VertexFormat.Mode, Matrix4f, Matrix4f, Consumer)}
     * @param renderType render type whose state was configured
     */
    void exit(ShaderInstance shader, RenderType renderType);

    /**
     * Returns whether this context performs skinning on the GPU.
     *
     * @return {@code true} when GPU skinning is active
     */
    boolean isGpuSkinning();

    /**
     * Dispatches GPU skinning for the requested vertex count when supported.
     *
     * @param numVertices number of vertices to process
     */
    void dispatchSkinning(int numVertices);

    /**
     * Applies the common shader state for a model draw.
     *
     * @param shader shader to configure, or {@code null}
     * @param mode vertex mode used by the draw
     * @param beforeShaderApply optional callback invoked before default uniforms are set
     * @param modelViewMatrix model-view transform for the draw
     * @param projectionMatrix projection transform for the draw
     * @param window current Minecraft window
     */
    default void setupShaderState(@Nullable ShaderInstance shader, VertexFormat.Mode mode, @Nullable Consumer<ShaderInstance> beforeShaderApply, Matrix4f modelViewMatrix, Matrix4f projectionMatrix, Window window) {
        if (shader != null) {
            if (beforeShaderApply != null) {
                beforeShaderApply.accept(shader);
            }
            shader.setDefaultUniforms(
                    mode,
                    modelViewMatrix,
                    projectionMatrix,
                    window
            );
            shader.apply();
        }
    }

}

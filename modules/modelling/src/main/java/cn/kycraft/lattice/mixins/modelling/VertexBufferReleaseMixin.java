package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.buffer.TerrainBufferLease;
import cn.kycraft.lattice.rendering.buffer.VertexBufferRetirement;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(VertexBuffer.class)
abstract class VertexBufferReleaseMixin implements TerrainBufferLease {
    @Shadow private int vertexBufferId;
    @Shadow private int indexBufferId;
    @Shadow private int arrayObjectId;

    @Unique private int lattice$readers;
    @Unique private boolean lattice$retired;
    @Unique private boolean lattice$awaitingPublication;

    // A cancellation after upload can leave the old CPU sort data pointing
    // at new vertices. An index-only upload must not change this marker.
    @Inject(method = "upload", at = @At("RETURN"))
    private void lattice$uploaded(CallbackInfo callback) {
        lattice$awaitingPublication = true;
    }

    @Override
    public boolean lattice$awaitingPublication() {
        return lattice$awaitingPublication;
    }

    @Override
    public void lattice$publishVertices() {
        lattice$awaitingPublication = false;
    }

    @Override
    public boolean lattice$retainMesh() {
        RenderSystem.assertOnRenderThread();
        if (arrayObjectId <= 0 || lattice$retired) return false;
        lattice$readers++;
        return true;
    }

    @Override
    public void lattice$releaseMesh() {
        RenderSystem.assertOnRenderThread();
        if (lattice$readers == 0) throw new IllegalStateException("Terrain buffer released twice");
        if (--lattice$readers == 0 && lattice$retired) ((VertexBuffer)(Object)this).close();
    }

    // Both upload paths consult isInvalid(). The retired VAO remains drawable by
    // its existing readers only, even when a cancelled terrain job finishes late.
    @ModifyReturnValue(method = "isInvalid", at = @At("RETURN"))
    private boolean lattice$unavailable(boolean invalid) {
        return invalid || lattice$retired;
    }

    @Inject(method = "close", at = @At("HEAD"), cancellable = true)
    private void lattice$deferClose(CallbackInfo callback) {
        // Untouched terrain layers have no native objects. Invalidate the
        // wrapper once instead of entering the three deletion hooks per layer.
        if (arrayObjectId == 0 && vertexBufferId == 0 && indexBufferId == 0) {
            vertexBufferId = indexBufferId = arrayObjectId = -1;
            callback.cancel();
        } else if (lattice$readers != 0) {
            lattice$retired = true;
            callback.cancel();
        }
    }

    // Zero is reserved by GL. Vanilla sets all three fields to -1 on close, so an
    // upload racing a section unload sees an invalid buffer and cannot revive it.
    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;_glGenBuffers()I"), require = 2)
    private int lattice$newBuffer(Operation<Integer> allocate) {
        return VertexBufferRetirement.allocateOnUse() ? 0 : allocate.call();
    }

    @WrapOperation(method = "<init>", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;_glGenVertexArrays()I"), require = 1)
    private int lattice$newArray(Operation<Integer> allocate) {
        return VertexBufferRetirement.allocateOnUse() ? 0 : allocate.call();
    }

    @Inject(method = {"bind", "upload", "uploadIndexBuffer(Lcom/mojang/blaze3d/vertex/ByteBufferBuilder$Result;)V"},
            at = @At("HEAD"))
    private void lattice$allocateOnUse(CallbackInfo callback) {
        if (arrayObjectId != 0) return;
        RenderSystem.assertOnRenderThread();
        int vertices = 0;
        int indices = 0;
        try {
            vertices = GlStateManager._glGenBuffers();
            if (vertices == 0) throw new IllegalStateException("Cannot allocate terrain vertex buffer");
            indices = GlStateManager._glGenBuffers();
            if (indices == 0) throw new IllegalStateException("Cannot allocate terrain index buffer");
            int array = GlStateManager._glGenVertexArrays();
            if (array == 0) throw new IllegalStateException("Cannot allocate terrain vertex array");
            vertexBufferId = vertices;
            indexBufferId = indices;
            arrayObjectId = array;
        } catch (RuntimeException | Error failure) {
            // A renderer may retry the upload. Keep the wrapper unallocated on failure.
            if (indices != 0) RenderSystem.glDeleteBuffers(indices);
            if (vertices != 0) RenderSystem.glDeleteBuffers(vertices);
            throw failure;
        }
    }

    @WrapWithCondition(method = "close", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;glDeleteBuffers(I)V"))
    private boolean lattice$deleteBuffer(int name) {
        return name != 0 && !VertexBufferRetirement.enqueue(name, false);
    }

    @WrapWithCondition(method = "close", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/systems/RenderSystem;glDeleteVertexArrays(I)V"))
    private boolean lattice$deleteArray(int name) {
        return name != 0 && !VertexBufferRetirement.enqueue(name, true);
    }
}

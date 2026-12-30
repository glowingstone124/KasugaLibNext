package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.buffer.TerrainJob;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

@Mixin(SectionRenderDispatcher.class)
abstract class TerrainUploadQueueMixin {
    @Shadow private volatile boolean closed;
    @Unique private final Object lattice$submission = new Object();

    // The dispatcher's volatile closed check alone cannot exclude queue.add
    // between the final drain and disposal. Do not hold this lock while draining.
    @Inject(method = "dispose", at = @At("HEAD"))
    private void lattice$stopUploads(CallbackInfo callback) {
        synchronized (lattice$submission) {
            closed = true;
        }
    }

    @WrapMethod(method = "uploadSectionLayer")
    private CompletableFuture<Void> lattice$submitLayer(MeshData data, VertexBuffer target,
                                                       Operation<CompletableFuture<Void>> submit) {
        synchronized (lattice$submission) {
            if (!closed) return submit.call(data, target);
        }
        data.close();
        return CompletableFuture.completedFuture(null);
    }

    @WrapMethod(method = "uploadSectionIndexBuffer")
    private CompletableFuture<Void> lattice$submitIndex(ByteBufferBuilder.Result data, VertexBuffer target,
                                                       Operation<CompletableFuture<Void>> submit) {
        synchronized (lattice$submission) {
            if (!closed) return submit.call(data, target);
        }
        data.close();
        return CompletableFuture.completedFuture(null);
    }

    // Leave vanilla's executor and future chain intact. A stale task still
    // finishes and returns its builder, but must not overwrite a reused VAO.
    @WrapOperation(method = "uploadSectionLayer", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;runAsync(Ljava/lang/Runnable;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> lattice$layer(Runnable upload, Executor queue, Operation<CompletableFuture<Void>> run,
                                                 @Local(argsOnly = true) MeshData mesh) {
        return run.call(TerrainJob.Scope.guard(upload, mesh::close), queue);
    }

    @WrapOperation(method = "uploadSectionIndexBuffer", at = @At(value = "INVOKE",
            target = "Ljava/util/concurrent/CompletableFuture;runAsync(Ljava/lang/Runnable;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"))
    private CompletableFuture<Void> lattice$index(Runnable upload, Executor queue, Operation<CompletableFuture<Void>> run,
                                                 @Local(argsOnly = true) ByteBufferBuilder.Result indices) {
        return run.call(TerrainJob.Scope.guard(upload, indices::close), queue);
    }
}

package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.buffer.TerrainJob;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.SectionBufferBuilderPack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.concurrent.CompletableFuture;

@Mixin(targets = {
        "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask",
        "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$ResortTransparencyTask"
})
abstract class TerrainJobMixin implements TerrainJob {
    @Unique private volatile boolean lattice$cancelled;

    @Override
    public boolean lattice$cancelled() {
        return lattice$cancelled;
    }

    // reset() cancels the old task before another origin can use this slot.
    // Fence the final publication only. Never wait for compilation or a GPU upload.
    @Inject(method = "cancel", at = @At("HEAD"))
    private void lattice$cancelJob(CallbackInfo callback) {
        synchronized (this) {
            lattice$cancelled = true;
        }
    }

    @WrapMethod(method = "doTask")
    private CompletableFuture<?> lattice$submit(SectionBufferBuilderPack buffers, Operation<CompletableFuture<?>> run) {
        TerrainJob previous = TerrainJob.Scope.current();
        TerrainJob.Scope.set(this);
        try {
            return run.call(buffers);
        } finally {
            TerrainJob.Scope.set(previous);
        }
    }
}

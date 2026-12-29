package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.buffer.TerrainJob;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.CompiledSection;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(targets = "net.minecraft.client.renderer.chunk.SectionRenderDispatcher$RenderSection$RebuildTask")
abstract class TerrainRebuildTaskMixin {
    // Both the empty fast path and the upload completion can finish after a
    // camera move. Coordinates alone cannot detect a slot which moved back.
    @WrapOperation(method = {"doTask", "lambda$doTask$1"}, require = 2, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;setCompiled(Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$CompiledSection;)V"))
    private void lattice$commit(RenderSection section, CompiledSection result, Operation<Void> publish) {
        synchronized (this) {
            if (!((TerrainJob)this).lattice$cancelled()) publish.call(section, result);
        }
    }
}

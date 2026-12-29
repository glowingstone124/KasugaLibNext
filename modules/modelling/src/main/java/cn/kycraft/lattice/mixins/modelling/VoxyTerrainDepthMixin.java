package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.models.mc.compat.voxy.VoxyTerrainDepth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.NormalRenderPipeline", remap = false)
abstract class VoxyTerrainDepthMixin {
    @Inject(method = "finish(Lme/cortex/voxy/client/core/rendering/Viewport;III)V", at = @At("TAIL"), require = 0)
    private void lattice$terrainDepth(@Coerce Object viewport, int framebuffer, int width, int height, CallbackInfo ci) {
        VoxyTerrainDepth.capture(this, viewport);
    }
}

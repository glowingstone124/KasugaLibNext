package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.models.mc.compat.voxy.VoxyCompat;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "me.cortex.voxy.client.config.VoxyConfig", remap = false)
abstract class VoxyDimensionMixin {
    @Inject(method = "isRenderingEnabled()Z", at = @At("HEAD"), cancellable = true, require = 0)
    private void lattice$skipTerrainForScene(CallbackInfoReturnable<Boolean> result) {
        if (RenderSystem.isOnRenderThread() && VoxyCompat.terrainExcluded()) result.setReturnValue(false);
    }
}

package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.models.mc.compat.voxy.VoxyStandby;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "me.cortex.voxy.client.VoxyClientInstance", remap = false)
abstract class VoxySessionMixin {
    @Inject(method = "shutdown()V", at = @At("HEAD"), require = 0)
    private void lattice$releaseStandby(CallbackInfo ci) {
        VoxyStandby.clear();
    }
}

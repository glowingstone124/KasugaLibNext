package cn.kycraft.lattice.mixins.modelling;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.audio.Channel;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Channel.class)
abstract class ChannelLifetimeMixin {
    // SoundEngine.stopAll queues stop on the sound thread, then destroys channels on the caller.
    // Keep each channel's initialized check and OpenAL call together until that call has returned.
    @WrapMethod(method = {"stop", "destroy"}, require = 2, expect = 2)
    private void lattice$serializeSourceRelease(Operation<Void> operation) {
        synchronized (this) {
            operation.call();
        }
    }
}

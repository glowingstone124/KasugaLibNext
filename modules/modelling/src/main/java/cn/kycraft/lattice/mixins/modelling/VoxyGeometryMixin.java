package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.models.mc.compat.voxy.VoxyStandby;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.RenderResourceReuse", remap = false)
abstract class VoxyGeometryMixin {
    @ModifyReturnValue(method = "getGeometryBufferSize()J", at = @At("RETURN"), require = 0)
    private static long lattice$standbyBudget(long requested) {
        return VoxyStandby.geometryBudget(requested);
    }
}

package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.models.mc.compat.voxy.VoxyCompat;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = LevelRenderer.class, priority = 1200)
abstract class VoxyDimensionMixin {
    @Shadow private ClientLevel level;

    // Iris builds the VOXY macro and registers its uniforms at different times. Keep the
    // user's config stable for both. Only the renderer for this particular level opts out.
    @ModifyExpressionValue(method = {"voxy$createRenderer()V", "createRenderer()V"}, remap = false, require = 0,
            at = @At(value = "INVOKE", target = "Lme/cortex/voxy/client/config/VoxyConfig;isRenderingEnabled()Z"))
    private boolean lattice$allowTerrainForScene(boolean enabled) {
        return enabled && (level == null || !VoxyCompat.terrainExcluded(level.dimension()));
    }
}

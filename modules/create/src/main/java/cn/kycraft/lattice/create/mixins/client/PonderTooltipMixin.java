package cn.kycraft.lattice.create.mixins.client;

import com.mojang.blaze3d.systems.RenderSystem;
import net.createmod.ponder.foundation.PonderTooltipHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PonderTooltipHandler.class)
abstract class PonderTooltipMixin {
    // Recipe search also requests tooltips on workers. Ponder's hover state and progress bar
    // belong to the UI. Measuring it mid-reload can repopulate FontManager's cache with a closed atlas.
    @Inject(method = "addToTooltip", at = @At("HEAD"), cancellable = true, remap = false)
    private static void lattice$renderHoverHintOnClient(CallbackInfo callback) {
        if (!RenderSystem.isOnRenderThread()) callback.cancel();
    }
}

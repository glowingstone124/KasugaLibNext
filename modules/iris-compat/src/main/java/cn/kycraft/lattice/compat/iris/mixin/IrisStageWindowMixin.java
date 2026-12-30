package cn.kycraft.lattice.compat.iris.mixin;

import cn.kycraft.lattice.compat.iris.stages.IrisStagePreparation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
abstract class IrisStageWindowMixin implements IrisStagePreparation.FrameHook {
    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/platform/Window;updateDisplay()V"))
    private void lattice$advance(CallbackInfo info) {
        IrisStagePreparation.endFrame();
    }

    @Inject(method = "close", at = @At("HEAD"))
    private void lattice$finish(CallbackInfo info) {
        IrisStagePreparation.shutdown();
    }

    @WrapMethod(method = "updateLevelInEngines")
    private void lattice$window(ClientLevel level, Operation<Void> change) {
        if (level == null) change.call(level);
        else IrisStagePreparation.replace(() -> change.call(level));
    }
}

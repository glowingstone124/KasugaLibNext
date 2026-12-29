package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.models.mc.compat.voxy.VoxyStandby;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = LevelRenderer.class, priority = 1200)
abstract class VoxySceneMixin {
    @Shadow private ClientLevel level;

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void lattice$enterScene(ClientLevel next, CallbackInfo callback) {
        if (Minecraft.getInstance().levelRenderer == (Object) this) VoxyStandby.enter(level, next);
    }

    @Inject(method = {"onResourceManagerReload", "close"}, at = @At("HEAD"))
    private void lattice$clearScene(CallbackInfo callback) {
        if (Minecraft.getInstance().levelRenderer == (Object) this) VoxyStandby.clear();
    }

    @Inject(method = "onResourceManagerReload", at = @At("TAIL"))
    private void lattice$rebuildScene(CallbackInfo callback) {
        if (Minecraft.getInstance().levelRenderer == (Object) this) VoxyStandby.enter(null, level);
    }

    @WrapWithCondition(method = "voxy$shutdownRenderer()V", remap = false, require = 0, at = @At(value = "INVOKE",
            target = "Lme/cortex/voxy/client/core/VoxyRenderSystem;shutdown()V"))
    private boolean lattice$suspendTerrain(@Coerce Object renderer) {
        Minecraft client = Minecraft.getInstance();
        return client.levelRenderer != (Object) this || !VoxyStandby.suspend(level, client.level, renderer);
    }

    @Coerce
    @WrapOperation(method = "voxy$createRenderer()V", remap = false, require = 0, at = @At(value = "NEW",
            target = "me/cortex/voxy/client/core/VoxyRenderSystem"))
    private Object lattice$resumeTerrain(@Coerce Object engine, @Coerce Object services, Operation<Object> create) {
        if (Minecraft.getInstance().levelRenderer == (Object) this) {
            Object scene = VoxyStandby.take(engine, services);
            if (scene != null) return scene;
        }
        return create.call(engine, services);
    }
}

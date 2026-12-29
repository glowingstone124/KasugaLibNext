package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.models.mc.compat.voxy.VoxyCompat;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(value = SodiumWorldRenderer.class, remap = false)
abstract class WorldViewSodiumMixin {
    @Unique private float lattice$lastRoll;
    @Unique private ResourceKey<Level> lattice$dimension;

    @Inject(method = "setLevel(Lnet/minecraft/client/multiplayer/ClientLevel;)V", at = @At("RETURN"), require = 0)
    private void lattice$rememberLevel(ClientLevel level, CallbackInfo ci) {
        lattice$dimension = level == null ? null : level.dimension();
    }

    @Inject(method = "reload()V", at = @At("HEAD"), cancellable = true, require = 0)
    private void lattice$skipOutgoingReload(CallbackInfo ci) {
        // During setLevel, vanilla calls allChanged before Sodium switches levels. Rebuilding
        // the outgoing section manager here would start workers that setLevel immediately joins.
        ClientLevel next = Minecraft.getInstance().level;
        if (lattice$dimension == null || next == null || next.dimension() == lattice$dimension
                || MinecraftWorldViews.currentView() != null) return;
        if (!VoxyCompat.terrainExcluded(next.dimension()) && !VoxyCompat.terrainExcluded(lattice$dimension)) return;
        if (SodiumWorldRenderer.instanceNullable() == (Object) this) ci.cancel();
    }

    @Inject(method = "setupTerrain", at = @At("HEAD"))
    private void lattice$refreshVisibility(CallbackInfo ci) {
        // Sodium 0.6 already invalidates on position, yaw, pitch, fog and
        // projection changes. Only detached-camera roll needs an extra signal.
        var view = MinecraftWorldViews.currentView();
        if (view != null && view.roll() != lattice$lastRoll) {
            ((SodiumWorldRenderer) (Object) this).scheduleTerrainUpdate();
            lattice$lastRoll = view.roll();
        }
    }
}

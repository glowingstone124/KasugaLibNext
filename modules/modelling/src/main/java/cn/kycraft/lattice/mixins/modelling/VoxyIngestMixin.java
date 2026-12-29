package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.models.mc.compat.voxy.VoxyCompat;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "me.cortex.voxy.common.world.service.VoxelIngestService", remap = false)
abstract class VoxyIngestMixin {
    @Inject(method = "tryIngestChunk(Lme/cortex/voxy/commonImpl/WorldIdentifier;Lnet/minecraft/world/level/chunk/LevelChunk;)Z",
            at = @At("HEAD"), cancellable = true, require = 0)
    private static void lattice$skipSceneChunk(@Coerce Object world, LevelChunk chunk, CallbackInfoReturnable<Boolean> result) {
        if (chunk != null && VoxyCompat.terrainExcluded(chunk.getLevel().dimension())) result.setReturnValue(false);
    }
}

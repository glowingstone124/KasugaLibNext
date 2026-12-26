package cn.kycraft.lattice.create.mixins.client;

import cn.kycraft.lattice.create.client.RailwayWarningScreen;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.serialization.Dynamic;
import net.minecraft.client.gui.screens.worldselection.WorldOpenFlows;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;
import net.minecraft.world.level.storage.LevelSummary;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Checks existing single-player worlds after NeoForge reads level.dat and before resource loading. */
@Mixin(WorldOpenFlows.class)
public abstract class WorldOpenFlowsMixin {
    @WrapOperation(method = "openWorldLoadLevelData", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/client/gui/screens/worldselection/WorldOpenFlows;openWorldCheckVersionCompatibility(" +
            "Lnet/minecraft/world/level/storage/LevelStorageSource$LevelStorageAccess;" +
            "Lnet/minecraft/world/level/storage/LevelSummary;Lcom/mojang/serialization/Dynamic;Ljava/lang/Runnable;)V"))
    private void lattice$checkRailwayData(WorldOpenFlows flows, LevelStorageAccess storage, LevelSummary summary,
                                          Dynamic<?> data, Runnable onFail, Operation<Void> original) {
        Runnable resume = () -> original.call(flows, storage, summary, data, onFail);
        if (summary.isCompatible()) RailwayWarningScreen.check(storage, resume, onFail);
        else resume.run();
    }
}

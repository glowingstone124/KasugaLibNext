package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.models.mc.preview.LivePreviewCommands;
import net.minecraft.client.multiplayer.ClientPacketListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Refuses {@code /lattice_models} and {@code /lattice_preview} command input locally outside a
 * private local singleplayer world, before {@code ClientPacketListener#sendCommand} would send
 * an unknown command to the server.
 */
@Mixin(ClientPacketListener.class)
abstract class ClientCommandGuardMixin {
    @Inject(method = "sendCommand", at = @At("HEAD"), cancellable = true)
    private void lattice$guardPreviewCommands(String command, CallbackInfo callback) {
        if (LivePreviewCommands.guardClientCommand(command)) {
            callback.cancel();
        }
    }
}

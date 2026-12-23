package cn.kycraft.lattice;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/** Displays nightly updates locally when a player joins a world. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class NightlyUpdateNotice {
    private NightlyUpdateNotice() {}

    /**
     * Delivers the startup check on the client thread while the original login is still active.
     *
     * @param event login for the local player in singleplayer or multiplayer
     */
    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        Minecraft client = Minecraft.getInstance();
        NightlyUpdates.result().thenAcceptAsync(result -> {
            if (result.isEmpty() || client.player != event.getPlayer()) return;
            NightlyUpdates.Update update = result.get();
            Component download = Component.translatable("lattice.update.download")
                    .withStyle(ChatFormatting.AQUA, ChatFormatting.UNDERLINE)
                    .withStyle(style -> style.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, update.downloadUrl())));
            client.player.displayClientMessage(Component.translatable("lattice.update.nightly",
                    update.current(), update.latest(), download), false);
        }, client);
    }
}

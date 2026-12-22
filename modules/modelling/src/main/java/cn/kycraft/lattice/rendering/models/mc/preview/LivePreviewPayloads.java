package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.Lattice;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Registers the preview command payload channels and dispatches them to the server handler on
 * the main thread.
 */
@EventBusSubscriber(modid = Lattice.MODID)
public final class LivePreviewPayloads {
    private LivePreviewPayloads() {
    }

    /**
     * Registers the preview payloads during the networking registration event.
     *
     * @param event payload registration event
     */
    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1").optional();
        registrar.playToServer(PreviewPlacePayload.TYPE, PreviewPlacePayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> withPlayer(context,
                        player -> LivePreviewServer.place(player, payload))));
        registrar.playToServer(PreviewRemovePayload.TYPE, PreviewRemovePayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> withPlayer(context,
                        player -> LivePreviewServer.remove(player, payload))));
        registrar.playToServer(PreviewClearPayload.TYPE, PreviewClearPayload.CODEC,
                (payload, context) -> context.enqueueWork(() -> withPlayer(context,
                        player -> LivePreviewServer.clear(player, payload))));
    }

    private static void withPlayer(IPayloadContext context, java.util.function.Consumer<ServerPlayer> action) {
        if (context.player() instanceof ServerPlayer player) {
            action.accept(player);
        }
    }
}

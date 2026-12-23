package cn.kycraft.lattice.rendering.output.mc.stream;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
/** Forwards server tick, logout, and stopping events to camera chunk subscriptions. */
@EventBusSubscriber public final class CameraChunkServerEvents {
    /** Creates the event subscriber holder. */
    public CameraChunkServerEvents() {
    }

    /**
     * Handles the server tick event.
     *
     * @param event server tick event
     */
    @SubscribeEvent public static void tick(ServerTickEvent.Post event) { CameraChunkServer.tick(event.getServer()); }
    /**
     * Handles a player logout event.
     *
     * @param event player logout event
     */
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) CameraChunkServer.removePlayer(p.getUUID());
    }
    /**
     * Handles server shutdown.
     *
     * @param event server stopping event
     */
    @SubscribeEvent public static void stop(ServerStoppingEvent event) { CameraChunkServer.stop(event.getServer()); }
}

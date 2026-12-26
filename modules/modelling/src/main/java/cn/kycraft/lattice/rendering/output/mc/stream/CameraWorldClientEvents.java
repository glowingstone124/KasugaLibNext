package cn.kycraft.lattice.rendering.output.mc.stream;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
/** Forwards client ticks to entities in isolated camera levels. */
@EventBusSubscriber(value = Dist.CLIENT) public final class CameraWorldClientEvents {
    /** Creates the client event subscriber holder. */
    public CameraWorldClientEvents() {
    }

    /**
     * Ticks camera entities after the client tick.
     *
     * @param event client tick event
     */
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) { CameraChunkClient.tickEntities(); }
}

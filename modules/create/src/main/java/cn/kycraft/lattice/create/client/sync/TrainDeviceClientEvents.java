package cn.kycraft.lattice.create.client.sync;

import cn.kycraft.lattice.create.content.train.device.sync.TrainDeviceSyncClient;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

public final class TrainDeviceClientEvents {
    /** Reconcile late client train instances and pending baselines on the client thread. */
    public static void tick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        var client = net.minecraft.client.Minecraft.getInstance();
        if (client.level != null && client.getConnection() != null)
            TrainDeviceSyncClient.tick(id -> com.simibubi.create.Create.RAILWAYS.sided(client.level).trains.get(id));
    }

    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        TrainDeviceSyncClient.clearAll();
    }
}

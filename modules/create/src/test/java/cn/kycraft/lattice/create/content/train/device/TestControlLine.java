package cn.kycraft.lattice.create.content.train.device;

import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Explicit, switchable through jumper for integration tests. */
public final class TestControlLine extends TrainDeviceSystem
        implements TrainDeviceManager.TrainLines {
    private static final TrainDeviceSystemType<TestControlLine> TYPE =
            TrainDeviceSystemType.of(
                    ResourceLocation.parse("lattice_test:through_jumper"), TestControlLine::new);
    public boolean connected = true;

    private TestControlLine(TrainDeviceManager manager) {
        super(manager);
    }

    public static TestControlLine install(TrainDeviceManager train) {
        if (TrainDeviceRegistry.get(TYPE.id()) == null)
            TrainDeviceRegistry.register(TYPE.id(), TYPE);
        return train.getOrCreateSystem(TYPE);
    }

    public boolean controlConnected(UUID from, UUID to) {
        return connected;
    }
}

package cn.kycraft.lattice.create.registration.train;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.content.equipment.InstalledDevice;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import org.junit.jupiter.api.Test;

import java.util.*;

class TrainDeviceRegTest {
    private static final class Probe implements InstalledDevice {
        private final List<String> history = new ArrayList<>();
    }

    private DeviceReg<Probe> definition() {
        return DeviceReg.register(
                new DeviceReg<>(
                        ResourceLocation.fromNamespaceAndPath("test", UUID.randomUUID().toString()),
                        "probe",
                        DeviceReg.Role.EQUIPMENT,
                        1,
                        (id, tag) -> new Probe(),
                        true));
    }

    @Test
    void onlyOptedInDevicesGetMobileCallbacksAndRebindingClosesThePreviousPort() {
        var device = definition();
        assertNull(TrainDeviceReg.find(device));
        var binding =
                TrainDeviceReg.bind(device)
                        .connect(
                                (location, runtime) -> {
                                    runtime.history.add("connect");
                                    return () -> runtime.history.add("close");
                                })
                        .inputs((probe, tick) -> probe.history.add("sample " + tick))
                        .monitors((probe, tick) -> probe.history.add("check " + tick))
                        .register();
        assertSame(binding, TrainDeviceReg.find(device));
        assertThrows(IllegalArgumentException.class, () -> TrainDeviceReg.bind(device).register());
        UUID id = UUID.randomUUID();
        var instance = binding.create(id, new CompoundTag());
        var mount = new TrainDeviceReg.Mount(id, null, null);
        var old = instance.mount(mount);
        instance.inputs(5);
        instance.monitors(5);
        var current = instance.mount(mount);
        old.close();
        assertEquals(
                List.of("connect", "sample 5", "check 5", "close", "connect"),
                instance.runtime().history);
        current.close();
        current.close();
        assertEquals(6, instance.runtime().history.size());
    }

    @Test
    void failureAcquiringALaterSystemReleasesOnlyAcquiredConnectionsInReverseOrder() {
        var train = TrainDeviceReg.bind(definition());
        train.connect((location, runtime) -> () -> runtime.history.add("1"));
        train.connect((location, runtime) -> () -> runtime.history.add("2"));
        train.connect(
                (location, runtime) -> {
                    throw new IllegalArgumentException("unavailable");
                });
        var instance = train.create(UUID.randomUUID(), new CompoundTag());
        assertThrows(IllegalArgumentException.class, () -> instance.mount(null));
        assertEquals(List.of("2", "1"), instance.runtime().history);
    }
}

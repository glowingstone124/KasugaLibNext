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
        var mount = new TrainDeviceReg.Mount(id, null,
                new cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation(
                        UUID.randomUUID(), 0, UUID.randomUUID(), net.minecraft.core.BlockPos.ZERO));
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

    @Test
    void failedRefreshAndSuccessfulRetryBothKeepTheSharedPortAlive() {
        var id = UUID.randomUUID();
        var location = new cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation(
                UUID.randomUUID(), 0, UUID.randomUUID(), net.minecraft.core.BlockPos.ZERO);
        var mount = new TrainDeviceReg.Mount(id, null, location);
        var events = new ArrayList<String>();
        AutoCloseable shared = () -> events.add("shared");
        var reject = new java.util.concurrent.atomic.AtomicBoolean();
        var device = TrainDeviceReg.bind(definition())
                .connectShared((at, runtime) -> shared)
                .connectShared((at, runtime) -> () -> events.add("separate"))
                .connectShared((at, runtime) -> {
                    if (reject.get()) throw new IllegalStateException("test");
                    return () -> events.add("last");
                }).create(id, new CompoundTag());

        var original = device.mount(mount);
        reject.set(true);
        assertThrows(IllegalStateException.class, () -> device.mount(mount));
        assertEquals(List.of("separate"), events);
        reject.set(false);
        var current = device.mount(mount);
        original.close();
        assertEquals(List.of("separate", "last", "separate"), events);
        current.close();
        assertEquals(List.of("separate", "last", "separate", "last", "separate", "shared"), events);
    }

    @Test
    void failedRetirementClosesTheReplacementIncludingTransferredHandles() {
        var id = UUID.randomUUID();
        var mount = new TrainDeviceReg.Mount(id, null,
                new cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation(
                        UUID.randomUUID(), 0, UUID.randomUUID(), net.minecraft.core.BlockPos.ZERO));
        var events = new ArrayList<String>();
        AutoCloseable shared = () -> events.add("shared");
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var instance = TrainDeviceReg.bind(definition())
                .connectShared((at, runtime) -> shared)
                .connectShared((at, runtime) -> {
                    int key = calls.incrementAndGet();
                    return () -> {
                        events.add("close " + key);
                        if (key <= 2) throw new IllegalStateException("failure " + key);
                    };
                }).create(id, new CompoundTag());
        var previous = instance.mount(mount);
        var failure = assertThrows(IllegalStateException.class, () -> instance.mount(mount));
        assertEquals("failure 1", failure.getSuppressed()[0].getMessage());
        assertEquals("failure 2", failure.getSuppressed()[1].getSuppressed()[0].getMessage());
        previous.close();
        assertEquals(List.of("close 1", "close 2", "shared"), events);
        instance.mount(mount).close();
        assertEquals(List.of("close 1", "close 2", "shared", "close 3", "shared"), events);
    }
}

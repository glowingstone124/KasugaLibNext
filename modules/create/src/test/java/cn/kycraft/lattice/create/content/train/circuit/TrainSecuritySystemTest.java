package cn.kycraft.lattice.create.content.train.circuit;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.security.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

import org.junit.jupiter.api.Test;

import java.util.*;

class TrainSecuritySystemTest {
    private static TrainDeviceLocation location(UUID carriage) {
        return new TrainDeviceLocation(UUID.randomUUID(), 0, carriage, BlockPos.ZERO);
    }

    private static TrainSecuritySystem.DeviceConnection provider(
            TrainSecuritySystem s, TrainDeviceLocation l, UUID id) {
        return s.register(
                l,
                id,
                new TrainSecuritySystem.Capability(
                        "sensor", TrainSignalProvider.Input::unavailable));
    }

    private static TrainSecuritySystem.DeviceConnection faultyProvider(
            TrainSecuritySystem system, TrainDeviceLocation location, UUID id) {
        var sensor = new TrainSignalProvider() {
            @Override
            public Input sample() {
                return Input.unavailable();
            }

            @Override
            public void resetTransientInput() {
                throw new IllegalStateException("sensor reset failed");
            }
        };
        return system.register(location, id, new TrainSecuritySystem.Capability("bad", sensor));
    }

    @Test
    void failedResetStillInvalidatesAndDeliversNextCarriagesSpeed() {
        var system = new TrainSecuritySystem(null);
        var a = location(UUID.randomUUID());
        var b = location(UUID.randomUUID());
        var first = faultyProvider(system, a, UUID.randomUUID());
        var second = provider(system, b, UUID.randomUUID());
        system.selectProvider(a, first.deviceId());
        system.selectProvider(b, second.deviceId());
        var valid = new ArrayList<Boolean>();
        var speeds = new ArrayList<Double>();
        var host = TrainSecuritySystem.Capability.endpoint("host");
        system.register(a, UUID.randomUUID(), host)
                .subscribe(TrainInputEvents.VALIDITY, m -> valid.add(m.payload().valid()));
        system.register(b, UUID.randomUUID(), host)
                .subscribe(TrainInputEvents.SPEED, m -> speeds.add(m.payload().metersPerSecond()));
        first.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(0), 10);
        system.sample(10);
        assertTrue(valid.getLast());
        second.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(3), 11);
        system.sample(11);
        assertFalse(valid.getLast());
        assertEquals(List.of(3d), speeds);

        first.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(1), 12);
        system.sample(12);
        assertTrue(valid.getLast());
        first.close();
        system.dispatch(a, 12);
        assertFalse(valid.getLast());
        assertFalse(first.active());
    }

    @Test
    void failedResetCannotStrandOtherPortsOnDisconnectOrRetirement() {
        var system = new TrainSecuritySystem(null);
        var location = location(UUID.randomUUID());
        var first = faultyProvider(system, location, UUID.randomUUID());
        var second = provider(system, location, UUID.randomUUID());
        system.selectProvider(location, first.deviceId());
        first.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(4), 8);
        system.sample(8);
        system.disconnect(location);
        assertFalse(first.active());
        assertFalse(second.active());
        assertTrue(system.providers(location).isEmpty());

        var restored = faultyProvider(system, location, first.deviceId());
        var host = system.register(location, UUID.randomUUID(),
                TrainSecuritySystem.Capability.endpoint("host"));
        var validity = new ArrayList<Boolean>();
        host.subscribe(TrainInputEvents.VALIDITY, m -> validity.add(m.payload().valid()));
        system.sample(9);
        assertEquals(List.of(false), validity);
        system.read(new CompoundTag());
        assertFalse(restored.active());
        assertFalse(host.active());
    }

    @Test
    void twoCarriagesNeverShareSelectedSourceOrPulses() {
        var s = new TrainSecuritySystem(null);
        var a = location(UUID.randomUUID());
        var b = location(UUID.randomUUID());
        UUID ai = UUID.randomUUID(), bi = UUID.randomUUID();
        var pa = provider(s, a, ai);
        var pb = provider(s, b, bi);
        var da = s.register(a, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("a"));
        var db = s.register(b, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("b"));
        List<Double> av = new ArrayList<>(), bv = new ArrayList<>();
        List<UUID> joints = new ArrayList<>();
        da.subscribe(TrainInputEvents.SPEED, m -> av.add(m.payload().metersPerSecond()));
        db.subscribe(TrainInputEvents.SPEED, m -> bv.add(m.payload().metersPerSecond()));
        db.subscribe(TrainInputEvents.JOINT, m -> joints.add(m.payload().eventId()));
        pa.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(1), 1);
        s.sample(1);
        assertTrue(av.isEmpty());
        s.selectProvider(a, ai);
        s.selectProvider(b, bi);
        pa.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(2), 2);
        pb.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(-3), 2);
        pa.emit(TrainInputEvents.JOINT, new TrainInputEvents.JointPassage(UUID.randomUUID(), 1), 2);
        s.sample(2);
        assertEquals(List.of(2d), av);
        assertEquals(List.of(-3d), bv);
        assertTrue(joints.isEmpty());
        s.setBypassed(a, ai, true);
        pa.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(9), 3);
        pb.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(-3), 3);
        s.sample(3);
        assertEquals(1, av.size());
        assertEquals(2, bv.size());
    }

    @Test
    void selectedIdentityPersistsWhenMissingAndNoAutomaticFallbackOccurs() {
        var s = new TrainSecuritySystem(null);
        var l = location(UUID.randomUUID());
        UUID id = UUID.randomUUID();
        var p = provider(s, l, id);
        s.selectProvider(l, id);
        p.close();
        var tag = new CompoundTag();
        s.write(tag);
        var restored = new TrainSecuritySystem(null);
        restored.read(tag);
        UUID other = UUID.randomUUID();
        provider(restored, l, other);
        assertFalse(restored.providers(l).getFirst().selected());
        provider(restored, l, id);
        assertTrue(
                restored.providers(l).stream()
                        .filter(v -> v.id().equals(id))
                        .findFirst()
                        .orElseThrow()
                        .selected());
    }

    @Test
    void switchingSourceDropsUndeliveredPassagesAndKeepsOccurrenceTick() {
        var s = new TrainSecuritySystem(null);
        var l = location(UUID.randomUUID());
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var pa = provider(s, l, a);
        var pb = provider(s, l, b);
        var host =
                s.register(l, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("host"));
        var messages = new ArrayList<CarriageEventBus.Message<TrainInputEvents.JointPassage>>();
        host.subscribe(TrainInputEvents.JOINT, messages::add);
        s.selectProvider(l, a);
        pa.emit(TrainInputEvents.JOINT, new TrainInputEvents.JointPassage(UUID.randomUUID(), 1), 2);
        s.selectProvider(l, b);
        pb.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(0), 5);
        pb.emit(TrainInputEvents.JOINT, new TrainInputEvents.JointPassage(UUID.randomUUID(), 1), 3);
        s.sample(5);
        assertEquals(1, messages.size());
        assertEquals(3, messages.getFirst().occurredTick());
        assertEquals(5, messages.getFirst().receivedTick());
    }

    @Test
    void missingTickPublishesInvalidityRatherThanReusingSpeed() {
        var s = new TrainSecuritySystem(null);
        var l = location(UUID.randomUUID());
        UUID id = UUID.randomUUID();
        var p = provider(s, l, id);
        s.selectProvider(l, id);
        var host =
                s.register(l, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("host"));
        List<Boolean> valid = new ArrayList<>();
        host.subscribe(TrainInputEvents.VALIDITY, m -> valid.add(m.payload().valid()));
        p.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(0), 10);
        s.sample(10);
        assertTrue(valid.getLast());
        s.sample(11);
        assertFalse(valid.getLast());
    }

    @Test
    void releaseProviderImmediatelyPublishesNullSelectionForLateSubscribers() {
        var s = new TrainSecuritySystem(null);
        var l = location(UUID.randomUUID());
        UUID id = UUID.randomUUID();
        var p = provider(s, l, id);
        s.selectProvider(l, id);
        p.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(5), 5);
        s.sample(5);

        // Queue a pulse before release to ensure old port invalidation still discards it.
        p.emit(TrainInputEvents.JOINT, new TrainInputEvents.JointPassage(UUID.randomUUID(), 1), 5);
        s.releaseProvider(l);
        assertTrue(s.providers(l).stream().noneMatch(TrainSecuritySystem.ProviderStatus::selected));
        s.dispatch(l, 5);

        var late =
                s.register(l, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("late"));
        List<TrainInputEvents.SourceValidity> replayed = new ArrayList<>();
        List<TrainInputEvents.JointPassage> joints = new ArrayList<>();
        late.subscribe(TrainInputEvents.VALIDITY, m -> replayed.add(m.payload()));
        late.subscribe(TrainInputEvents.JOINT, m -> joints.add(m.payload()));
        s.dispatch(l, 5);

        assertEquals(1, replayed.size());
        assertFalse(replayed.getFirst().valid());
        assertNull(replayed.getFirst().selectedSource());
        assertTrue(joints.isEmpty());
    }

    private static TrainSecuritySystem.DeviceConnection sensor(
            TrainSecuritySystem system, TrainDeviceLocation at, String group) {
        var provider = new TrainSignalProvider() {
            public Input sample() { return Input.unavailable(); }
            public String redundancyGroup() { return group; }
        };
        return system.register(at, UUID.randomUUID(), new TrainSecuritySystem.Capability(group, provider));
    }

    @Test
    void currentVoteBreaksOnlyQualifiedTiesAndNeverSplicesInputs() {
        var s = new TrainSecuritySystem(null);
        var at = location(UUID.randomUUID());
        var a = sensor(s, at, "drive");
        var b = sensor(s, at, "drive");
        var c = sensor(s, at, "drive");
        var d = sensor(s, at, "drive");
        var foreign = sensor(s, at, "other");
        s.selectProvider(at, a.deviceId());
        var host = s.register(at, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("LKJ"));
        List<Double> speeds = new ArrayList<>();
        List<Boolean> valid = new ArrayList<>();
        List<UUID> joints = new ArrayList<>();
        host.subscribe(TrainInputEvents.SPEED, event -> speeds.add(event.payload().metersPerSecond()));
        host.subscribe(TrainInputEvents.VALIDITY, event -> valid.add(event.payload().valid()));
        host.subscribe(TrainInputEvents.JOINT, event -> joints.add(event.payload().eventId()));
        assertEquals(1, s.minimumSources(at));
        a.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(-3), 1);
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(0), 1);
        s.sample(1);
        assertEquals(List.of(-3d), speeds);
        assertTrue(valid.getLast());

        s.minimumSources(at, 2);
        valid.clear();
        a.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(1), 2);
        a.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(1), 2);
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(-1), 2);
        foreign.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(1), 2);
        c.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(1), 1);
        s.sample(2);
        assertEquals(List.of(false), valid);
        assertEquals(List.of(-3d), speeds);
        var passage = new TrainInputEvents.JointPassage(UUID.randomUUID(), -1);
        a.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(-5), 3);
        a.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(0), 2);
        a.emit(TrainInputEvents.JOINT, passage, 3);
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(5), 3);
        b.emit(TrainInputEvents.JOINT, new TrainInputEvents.JointPassage(UUID.randomUUID(), 1), 3);
        c.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(5), 3);
        d.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(-5), 3);
        s.sample(3);
        s.sample(3);
        assertEquals(List.of(-3d, -5d), speeds);
        assertEquals(List.of(passage.eventId()), joints);
        assertTrue(valid.getLast());

        a.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(0), 4);
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(4), 4);
        c.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(4), 4);
        s.sample(4);
        assertEquals(4d, speeds.getLast());
        assertFalse(s.providers(at).getFirst().selected());
        s.setBypassed(at, c.deviceId(), true);
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(4), 5);
        c.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(4), 5);
        s.sample(5);
        assertFalse(valid.getLast());
        var saved = new CompoundTag();
        s.write(saved);
        var restored = new TrainSecuritySystem(null);
        restored.read(saved);
        assertEquals(2, restored.minimumSources(at));
        assertThrows(IllegalArgumentException.class, () -> restored.minimumSources(at, 0));
    }

    @Test
    void delayedSpeedNeverPublishesATransientValidPulse() {
        var s = new TrainSecuritySystem(null);
        var at = location(UUID.randomUUID());
        var a = provider(s, at, UUID.randomUUID());
        s.selectProvider(at, a.deviceId());
        var host = s.register(at, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("LKJ"));
        var events = new ArrayList<String>();
        host.subscribe(TrainInputEvents.SPEED, event -> events.add("speed"));
        host.subscribe(TrainInputEvents.VALIDITY, event -> events.add("" + event.payload().valid()));
        a.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(5), 1);
        s.sample(2);
        assertEquals(List.of("false"), events);
    }

    @Test
    void standbyReplaysItsOwnPreselectionModelOnTakeoverAndRecovery() {
        var s = new TrainSecuritySystem(null);
        var at = location(UUID.randomUUID());
        var a = sensor(s, at, "group");
        var b = sensor(s, at, "group");
        var host = s.register(at, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("host"));
        var models = new ArrayList<TrainInputEvents.Model>();
        host.subscribe(TrainInputEvents.MODEL, e -> models.add(e.payload()));
        var first = new TrainInputEvents.Model(cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.create());
        var second = new TrainInputEvents.Model(cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.lattice());
        a.emit(TrainInputEvents.MODEL, first, 0);
        b.emit(TrainInputEvents.MODEL, second, 0);
        s.sample(0);
        assertTrue(models.isEmpty());
        s.selectProvider(at, a.deviceId());
        a.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(3), 1);
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(3), 1);
        s.sample(1);
        assertEquals(List.of(first), models);
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(3), 2);
        s.sample(2);
        s.sample(3);
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(4), 4);
        s.sample(4);
        assertEquals(List.of(first, second, second), models);
    }

    @Test
    void missingSpeedPreservesModelAndIndependentEvents() {
        var s = new TrainSecuritySystem(null);
        var at = location(UUID.randomUUID());
        var source = provider(s, at, UUID.randomUUID());
        var host = s.register(at, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("host"));
        var events = new ArrayList<String>();
        host.subscribe(TrainInputEvents.MODEL, e -> events.add("model"));
        host.subscribe(TrainInputEvents.SIGNAL_TEST, e -> events.add("test"));
        host.subscribe(TrainInputEvents.VALIDITY, e -> events.add("valid=" + e.payload().valid()));
        s.selectProvider(at, source.deviceId());
        source.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(2), 1);
        s.sample(1);
        events.clear();
        source.emit(TrainInputEvents.MODEL, new TrainInputEvents.Model(
                cn.kycraft.lattice.create.content.train.drive.TrainGradeModel.create()), 2);
        source.emit(TrainInputEvents.SIGNAL_TEST, new TrainInputEvents.Signal(UUID.randomUUID(), true, true), 2);
        s.sample(2);
        assertEquals(List.of("model", "test", "valid=false"), events);
    }

    @Test
    void automaticHandoverPreservesIndependentPublicationsAndReplay() {
        var system = new TrainSecuritySystem(null);
        var at = location(UUID.randomUUID());
        var a = sensor(system, at, "group");
        var b = sensor(system, at, "group");
        var host = system.register(at, UUID.randomUUID(), TrainSecuritySystem.Capability.endpoint("host"));
        var live = new ArrayList<TrainInputEvents.Signal>();
        var replay = new ArrayList<TrainInputEvents.Signal>();
        host.subscribe(TrainInputEvents.SIGNAL_TEST, e -> live.add(e.payload()));
        system.selectProvider(at, a.deviceId());
        a.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(3), 1);
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(3), 1);
        system.sample(1);
        var signal = new TrainInputEvents.Signal(UUID.randomUUID(), true, true);
        a.emit(TrainInputEvents.SIGNAL_TEST, signal, 2);
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(4), 2);
        system.sample(2);
        assertTrue(a.active());
        assertEquals(List.of(signal), live);
        host.subscribe(TrainInputEvents.SIGNAL_TEST, e -> replay.add(e.payload()));
        b.emit(TrainInputEvents.SPEED, new TrainInputEvents.Speed(4), 3);
        system.sample(3);
        assertEquals(List.of(signal), replay);
        assertEquals(List.of(signal), live);
    }
}

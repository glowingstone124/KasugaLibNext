package cn.kycraft.lattice.create.content.train.device;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.compat.createconsist.CarriageDeviceState;
import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;
import cn.kycraft.lattice.create.compat.drive.NativeTdsCarrier;
import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.*;
import cn.kycraft.lattice.create.content.train.drive.*;
import cn.kycraft.lattice.create.registration.train.CarriageSystemReg;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.entity.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import org.junit.jupiter.api.Test;

import java.util.*;

class CarriageDeviceManagerTest {
    private static Train train(int count) {
        var cars = new ArrayList<Carriage>();
        for (int i = 0; i < count; ++i)
            cars.add(
                    new Carriage(
                            new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0));
        return new Train(
                UUID.randomUUID(), null, null, cars, Collections.nCopies(count - 1, 4), true, 0);
    }

    private static CabConnection master(CarriageDeviceManager car, CabCommand.Reverser direction) {
        UUID id = UUID.randomUUID();
        var cab = car.circuit().registerCab(car.location(BlockPos.ZERO), id, "cab");
        car.circuit().selectCab(id);
        cab.submit(new CabInput(direction, 1, 0, 0, false));
        return cab;
    }

    @Test
    void onlyPoweredCarsOnTheSameJumperFollowTheMaster() {
        var manager = TrainDeviceManager.getManager(train(3));
        var a = manager.carriages().getFirst();
        var trailer = manager.carriages().get(1);
        var b = manager.carriages().getLast();
        for (var car : manager.carriages())
            car.reportDynamics(
                    new TrainDynamicsSystem.CarEquipment(
                            1000,
                            List.of(new TrainDynamicsSystem.Axle(car == trailer ? 0 : 1200, 2000)),
                            0,
                            0));
        master(a, CabCommand.Reverser.FORWARD);
        master(b, CabCommand.Reverser.REVERSE);
        assertEquals(0, CreateDriveAdapter.step(manager, 1, 0).orElseThrow(), 1e-10);
        assertFalse(manager.circuit().sharedExecutionConflict());
        assertEquals(1, a.circuit().resolution().command().signedTraction());
        assertEquals(-1, b.circuit().resolution().command().signedTraction());
        var cable = TestControlLine.install(manager);
        assertEquals(0, CreateDriveAdapter.step(manager, 2, 0).orElseThrow(), 1e-10);
        assertTrue(manager.circuit().sharedExecutionConflict());
        assertTrue(a.circuit().resolution().tractionBlocked());
        assertTrue(b.circuit().resolution().tractionBlocked());
        b.circuit().releaseCab();
        assertEquals(.002, CreateDriveAdapter.step(manager, 3, 0).orElseThrow(), 1e-10);
        assertEquals(0, trailer.circuit().resolution().command().traction());
        assertEquals(1, b.circuit().resolution().command().traction());
        var host = b.circuit().registerMonitor(UUID.randomUUID(), "LKJ");
        host.drive(new MonitorOutput(true, 1, true));
        assertEquals(
                .1 - 800d / 1200000, CreateDriveAdapter.step(manager, 4, .1).orElseThrow(), 1e-10);
        assertTrue(b.circuit().resolution().emergency());
        assertFalse(a.circuit().resolution().emergency());
        assertEquals(1, a.circuit().resolution().command().traction());
        cable.connected = false;
        manager.prepareControl(null, 5);
        assertTrue(b.circuit().resolution().emergency());
        assertEquals(0, b.circuit().resolution().command().traction());
    }

    static class Probe implements CarriageDeviceSystem {
        int scans;
        int cycles;

        public void scan(Level level) {
            scans++;
        }

        int monitors;

        public void updateInputs(Level level) {
            cycles++;
        }

        public void updateMonitors(Level level) {
            monitors++;
        }

        public void saveCarriage(CompoundTag tag) {
            tag.putInt("cycles", cycles);
        }

        public void loadCarriage(CompoundTag tag) {
            cycles = tag.getInt("cycles");
        }
    }

    @Test
    void replacingPhysicalMirrorMovesRuntimeWithoutDoubleTickOrStaleAuthority() {
        var type =
                CarriageSystemReg.create(
                        ResourceLocation.parse("lattice_test:mirror"), car -> new Probe());
        type.register(false);
        var id = UUID.randomUUID();
        var old = TrainDeviceManager.getManager(NativeTdsCarrier.create(id, UUID.randomUUID()));
        var next = TrainDeviceManager.getManager(NativeTdsCarrier.create(id, UUID.randomUUID()));
        var car = old.findCarriage(id);
        var probe = type.get(car);
        var handle = master(car, CabCommand.Reverser.FORWARD);
        var position = car.location(BlockPos.ZERO);
        old.prepareControl(null, 8);
        var body = next.getTrain().carriages.getFirst();
        CarriageDeviceState.transfer(
                (CarriageDeviceState) car.carriage(), (CarriageDeviceState) body);
        next.markConsistDirty();
        next.prepareControl(null, 8);
        assertSame(car, next.findCarriage(id));
        assertSame(probe, type.get(car));
        assertFalse(handle.active());
        assertThrows(IllegalArgumentException.class, () -> next.carriage(position));
        assertEquals(1, probe.scans);
        assertEquals(1, probe.cycles);
        assertEquals(1, probe.monitors);
        next.prepareControl(null, 9);
        assertEquals(2, probe.scans);
        assertEquals(2, probe.cycles);
        assertEquals(2, probe.monitors);
        var saved = car.store().write();
        var loaded = TrainDeviceManager.getManager(NativeTdsCarrier.create(id, UUID.randomUUID()));
        ((CarriageDeviceState) loaded.getTrain().carriages.getFirst())
                .lattice$deviceState()
                .read(saved);
        assertEquals(2, type.get(loaded.findCarriage(id)).cycles);
    }

    @Test
    void discardedTrainCannotReclaimMovedCarriageEvenWhenItRetainsItsList() {
        var source = train(1);
        var target = train(1);
        var old = TrainDeviceManager.getManager(source);
        var next = TrainDeviceManager.getManager(target);
        var moving = old.carriages().getFirst();
        var oldCab = master(moving, CabCommand.Reverser.FORWARD);
        old.prepareControl(null, 1);
        assertTrue(old.circuit().resolution().controlled());
        assertEquals(1.0, old.circuit().resolution().command().traction(), 1e-10);

        target.carriages.add(moving.carriage());
        moving.carriage().setTrain(target);
        next.remapConsistIfNeeded();
        old.remapConsistIfNeeded();
        assertNull(old.findCarriage(moving.id()));
        assertSame(moving, next.findCarriage(moving.id()));
        assertSame(next, moving.trainManager());
        assertFalse(oldCab.active());

        old.prepareControl(null, 2);
        assertFalse(old.circuit().resolution().controlled());
        assertEquals(0.0, old.circuit().resolution().command().traction(), 1e-10);
        old.circuit().refreshActuators();
        assertFalse(old.circuit().resolution().controlled());
        assertEquals(0.0, old.circuit().resolution().command().traction(), 1e-10);
    }

    @Test
    void duplicateIdentityIsolatesOldCarriagesAndPreservesStoreUntilRecovered() {
        var type =
                CarriageSystemReg.create(
                        ResourceLocation.parse("lattice_test:identity_isolation"), car -> new Probe());
        type.register(false);
        var t = train(2);
        var manager = TrainDeviceManager.getManager(t);
        var a = manager.carriages().get(0);
        var b = manager.carriages().get(1);
        var probeA = type.get(a);
        var probeB = type.get(b);
        manager.prepareControl(null, 1);
        assertEquals(1, probeA.cycles);
        assertEquals(1, probeB.cycles);

        // Equal-length replacement: replace B with C whose UUID duplicates A.
        var cCarriage =
                new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0);
        ((CarriageIdentity) cCarriage).lattice$setCarriageId(a.id());
        cCarriage.setTrain(t);
        t.carriages.set(1, cCarriage);
        manager.markConsistDirty();

        manager.prepareControl(null, 2);
        assertNull(manager.findCarriage(b.id()));
        assertNull(manager.findCarriage(a.id()));
        assertTrue(manager.carriages().isEmpty());
        assertEquals(1, probeA.cycles, "A must not run while consist identities are invalid");
        assertEquals(1, probeB.cycles, "departed B must not receive callbacks");

        // Recover C to a unique UUID: routing rebuilds and A's Store state is preserved.
        UUID cId = UUID.randomUUID();
        ((CarriageIdentity) cCarriage).lattice$setCarriageId(cId);
        manager.markConsistDirty();
        manager.prepareControl(null, 3);
        assertNull(manager.findCarriage(b.id()));
        assertSame(a, manager.findCarriage(a.id()));
        assertNotNull(manager.findCarriage(cId));
        assertEquals(2, probeA.cycles);
        assertEquals(1, probeB.cycles);
        var savedA = a.store().write();
        var loaded = TrainDeviceManager.getManager(NativeTdsCarrier.create(a.id(), UUID.randomUUID()));
        ((CarriageDeviceState) loaded.getTrain().carriages.getFirst())
                .lattice$deviceState()
                .read(savedA);
        assertEquals(2, type.get(loaded.findCarriage(a.id())).cycles);
        var savedB = b.store().write();
        var loadedB = TrainDeviceManager.getManager(NativeTdsCarrier.create(b.id(), UUID.randomUUID()));
        ((CarriageDeviceState) loadedB.getTrain().carriages.getFirst())
                .lattice$deviceState()
                .read(savedB);
        assertEquals(1, type.get(loadedB.findCarriage(b.id())).cycles);
    }

    @Test
    void automaticEmergencyLatchDoesNotAutoReleaseAfterReconsistUntilMonitorReconnects() {
        var source = train(1);
        var target = train(1);
        var old = TrainDeviceManager.getManager(source);
        var next = TrainDeviceManager.getManager(target);
        var car = old.carriages().getFirst();
        UUID monitorId = UUID.randomUUID();
        var mon = car.circuit().registerMonitor(car.location(BlockPos.ZERO), monitorId, "LKJ");

        // Latch an automatic emergency brake while moving, then withdraw the request in motion.
        source.speed = 0.5;
        mon.drive(new MonitorOutput(true, 1.0, true, true));
        old.prepareControl(null, 1);
        assertTrue(car.circuit().resolution().emergency());

        mon.drive(MonitorOutput.clear());
        old.prepareControl(null, 2);
        assertTrue(car.circuit().resolution().emergency(), "latch holds while moving");

        // Move carriage to target without reconnecting the monitor; come to a stop.
        target.carriages.add(car.carriage());
        car.carriage().setTrain(target);
        target.speed = 0.0;
        next.remapConsistIfNeeded();
        old.remapConsistIfNeeded();
        assertFalse(mon.active());

        next.prepareControl(null, 3);
        assertTrue(
                car.circuit().resolution().emergency(),
                "un-reconnected monitor must keep automatic emergency brake latched at standstill");

        // Re-register monitor and confirm withdrawal at standstill -> latch releases.
        var monNext = car.circuit().registerMonitor(car.location(BlockPos.ZERO), monitorId, "LKJ");
        monNext.drive(MonitorOutput.clear());
        next.prepareControl(null, 4);
        assertFalse(
                car.circuit().resolution().emergency(),
                "reconnected monitor confirming clear at standstill should release automatic latch");
    }

    @Test
    void unbindClearsStaleEquipmentSoMovedCarriageDoesNotCarryOldGradeOrMassToNewTrain() {
        var source = train(1);
        var target = train(1);
        var old = TrainDeviceManager.getManager(source);
        var next = TrainDeviceManager.getManager(target);
        var moving = old.carriages().getFirst();
        moving.reportDynamics(
                new TrainDynamicsSystem.CarEquipment(
                        50_000, List.of(new TrainDynamicsSystem.Axle(0, 100_000)), 0, 0, -20_000));
        assertNotNull(moving.equipment());

        target.carriages.add(moving.carriage());
        moving.carriage().setTrain(target);
        next.remapConsistIfNeeded();
        old.remapConsistIfNeeded();

        assertNull(moving.equipment(), "moving carriage to another train must clear stale CarEquipment");
    }

    @Test
    void neighbourReturnsNullWhenCarriageIsDetached() {
        var manager = TrainDeviceManager.getManager(train(2));
        var car = manager.carriages().getFirst();
        assertNotNull(car.neighbour(false));
        car.unbind(manager);
        assertNull(car.neighbour(true));
        assertNull(car.neighbour(false));
    }

    @Test
    void connectedMastersSuppressHandlesUntilTheDriverReleasesOneEnd() {
        var independent = TrainDeviceManager.getManager(train(1));
        var control = independent.carriages().getFirst();
        master(control, CabCommand.Reverser.FORWARD);
        var manager = TrainDeviceManager.getManager(train(2));
        var front = manager.carriages().getFirst();
        var rear = manager.carriages().getLast();
        master(front, CabCommand.Reverser.FORWARD);
        var other = master(rear, CabCommand.Reverser.REVERSE);
        other.submit(new CabInput(CabCommand.Reverser.REVERSE, .6, .2, .7, false));
        manager.prepareControl(null, 1);
        independent.prepareControl(null, 1);
        assertFalse(independent.circuit().sharedExecutionConflict());
        assertFalse(control.circuit().resolution().emergency());
        assertEquals(1, control.circuit().resolution().command().traction());
        assertFalse(manager.circuit().sharedExecutionConflict());
        TestControlLine.install(manager);
        manager.prepareControl(null, 2);
        independent.prepareControl(null, 2);
        assertFalse(independent.circuit().sharedExecutionConflict());
        assertFalse(control.circuit().resolution().emergency());
        assertEquals(1, control.circuit().resolution().command().traction());
        assertTrue(manager.circuit().sharedExecutionConflict());
        assertEquals(0, rear.circuit().resolution().command().brake());
        assertEquals(0, front.circuit().resolution().command().traction());
        rear.circuit().releaseCab();
        manager.prepareControl(null, 3);
        independent.prepareControl(null, 3);
        assertFalse(independent.circuit().sharedExecutionConflict());
        assertFalse(control.circuit().resolution().emergency());
        assertEquals(1, control.circuit().resolution().command().traction());
        assertTrue(manager.circuit().following(rear.location(BlockPos.ZERO)));
        assertEquals(1, rear.circuit().resolution().command().traction());
        assertEquals(0, rear.circuit().resolution().command().brake());
        other.submit(new CabInput(CabCommand.Reverser.REVERSE, 0, 0, 0, true));
        manager.prepareControl(null, 4);
        independent.prepareControl(null, 4);
        assertFalse(independent.circuit().sharedExecutionConflict());
        assertFalse(control.circuit().resolution().emergency());
        assertEquals(1, control.circuit().resolution().command().traction());
        assertTrue(rear.circuit().resolution().emergency());
    }

    @Test
    void exceptionCutsTractionRequiresAZeroAndNeverSuppressesEmergency() {
        var manager = TrainDeviceManager.getManager(train(2));
        var car = manager.carriages().getFirst();
        var follower = manager.carriages().getLast();
        master(follower, CabCommand.Reverser.FORWARD);
        follower.circuit().releaseCab();
        TestControlLine.install(manager);
        var cab = master(car, CabCommand.Reverser.FORWARD);
        var circuit = car.circuit();
        assertTrue(CreateDriveAdapter.step(manager, 1, .1).orElseThrow() > .1);
        var faulty = ResourceLocation.parse("lattice_test:failed_constraints");
        cn.kycraft.lattice.create.content.train.circuit.TrainCircuitProfiles.register(faulty,
                (input, monitors) -> { throw new IllegalStateException("test"); });
        circuit.selectProfile(faulty);
        manager.prepareControl(null, 2);
        assertTrue(circuit.protectionFault(car.location(BlockPos.ZERO)));
        assertEquals(0, follower.circuit().resolution().command().traction());
        assertEquals(0, circuit.resolution().command().traction());
        assertEquals(0, circuit.resolution().command().brake());
        circuit.selectProfile(cn.kycraft.lattice.create.content.train.circuit.TrainCircuitProfiles.BASIC);
        manager.prepareControl(null, 3);
        assertEquals(0, circuit.resolution().command().traction());
        cab.submit(CabInput.idle());
        manager.prepareControl(null, 4);
        cab.submit(new CabInput(CabCommand.Reverser.FORWARD, 1, 0, 0, false));
        manager.prepareControl(null, 5);
        assertEquals(1, circuit.resolution().command().traction());
        assertEquals(1, follower.circuit().resolution().command().traction());
        var guard = circuit.registerMonitor(UUID.randomUUID(), "monitor");
        guard.drive(new MonitorOutput(true, 1, true));
        circuit.selectProfile(faulty);
        assertTrue(CreateDriveAdapter.step(manager, 6, .1).orElseThrow() < .1);
        assertTrue(manager.circuit().resolution().emergency());
        assertEquals(0, circuit.resolution().command().traction());
    }

    @Test
    void reverseAndZeroCannotReleaseAnEmergencyEvenWithZeroFallback() {
        var manager = TrainDeviceManager.getManager(train(1));
        var car = manager.carriages().getFirst();
        var circuit = car.circuit();
        var guard = circuit.registerMonitor(UUID.randomUUID(), "monitor");
        guard.drive(new MonitorOutput(true, 1, true));
        manager.prepareControl(null, 1);
        guard.drive(MonitorOutput.clear());
        var speed = cn.kycraft.lattice.create.content.train.circuit.CircuitLines.SPEED;
        var moving = circuit.lines().provide(speed, () -> -.3);
        circuit.lines().provide(speed, () -> 0);
        circuit.resetEmergency();
        manager.prepareControl(null, 2);
        assertTrue(circuit.resolution().emergency());
        moving.close();
        circuit.resetEmergency();
        manager.prepareControl(null, 3);
        assertFalse(circuit.resolution().emergency());
    }

    @Test
    void writerFailurePreservesOnlyTheLastCompleteSnapshotAndClearsOnRetry() {
        var store = new CarriageDeviceState.Store();
        var state = new CompoundTag();
        state.putInt("n", 1);
        store.persist("A", () -> state);
        store.write();
        state.putInt("n", 2);
        store.persist("A", () -> { throw new IllegalStateException("test"); });
        store.persist("B", () -> state);
        var snapshot = store.write();
        assertEquals(1, snapshot.getCompound("A").getInt("n"));
        assertEquals(2, snapshot.getCompound("B").getInt("n"));
        assertTrue(store.errors().containsKey("A/save"));
        store.persist("A", () -> state);
        assertEquals(2, store.write().getCompound("A").getInt("n"));
        assertTrue(store.errors().isEmpty());
    }

    @Test
    void localConflictTracksThePhysicalControlGroupWhenTheJumperChanges() {
        var manager = TrainDeviceManager.getManager(train(2));
        var line = TestControlLine.install(manager);
        for (var car : manager.carriages()) master(car, CabCommand.Reverser.FORWARD);
        long tick = 0;
        for (boolean connected : new boolean[]{false, true, false}) {
            line.connected = connected;
            manager.prepareControl(null, ++tick);
            assertEquals(connected, manager.circuit().sharedExecutionConflict());
            for (var car : manager.carriages()) {
                assertEquals(connected, manager.circuit().controlConflict(car.location(BlockPos.ZERO)));
                assertEquals(connected, car.circuit().sharedExecutionConflict());
            }
        }
    }
}

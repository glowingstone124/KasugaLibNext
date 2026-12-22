package cn.kycraft.lattice.create.content.train.device;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.compat.createconsist.CarriageDeviceState;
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
        target.carriages.add(moving.carriage());
        moving.carriage().setTrain(target);
        next.remapConsistIfNeeded();
        old.remapConsistIfNeeded();
        assertNull(old.findCarriage(moving.id()));
        assertSame(moving, next.findCarriage(moving.id()));
        assertSame(next, moving.trainManager());
        assertFalse(oldCab.active());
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
}

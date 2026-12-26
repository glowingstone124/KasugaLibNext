package cn.kycraft.lattice.create.content.train.circuit;

import static cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.*;
import static cn.kycraft.lattice.create.content.train.drive.CabCommand.Reverser.*;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.drive.*;
import cn.kycraft.lattice.create.content.train.security.*;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import org.junit.jupiter.api.Test;

import java.util.*;

class TrainCircuitSystemTest {
    private static final UUID CAB = new UUID(0, 1),
            OTHER = new UUID(0, 2),
            A = new UUID(0, 3),
            B = new UUID(0, 4);

    @Test
    void staleCabConnectionCannotRemoveReplacementPlacement() {
        var circuit = new TrainCircuitSystem(null);
        var location = new TrainDeviceLocation(UUID.randomUUID(), 0, UUID.randomUUID(), net.minecraft.core.BlockPos.ZERO);
        var first = circuit.registerCab(location, CAB, "console");
        first.placement(net.minecraft.core.Direction.NORTH);
        circuit.selectCab(location, CAB);
        var replacement = circuit.registerCab(location, CAB, "console");
        replacement.placement(net.minecraft.core.Direction.SOUTH);
        first.close();
        first.placement(net.minecraft.core.Direction.EAST);
        assertEquals(net.minecraft.core.Direction.SOUTH, circuit.selectedCab(location).orElseThrow().facing());
        replacement.close();
        assertTrue(circuit.selectedCab(location).isEmpty());
    }

    @Test
    void stoppedEmergencyResetAlsoRequiresTheSelectedTractionHandleAtZero() {
        var circuit = new TrainCircuitSystem(null);
        var cab = circuit.registerCab(CAB, "front");
        cab.submit(new CabInput(FORWARD, 1, 0, 0, false));
        circuit.selectCab(CAB);
        var monitor = circuit.registerMonitor(A, "monitor");
        monitor.drive(new MonitorOutput(false, 0, true));
        circuit.resolve();
        monitor.drive(MonitorOutput.clear());
        circuit.observeSpeed(0);
        circuit.resetEmergency();
        assertTrue(circuit.resolve().emergency());
        cab.submit(new CabInput(FORWARD, 0, 0, 0, false));
        circuit.resetEmergency();
        assertFalse(circuit.resolve().emergency());
    }

    @Test
    void stoppedTripReleasesBrakesButAcceptsOnlyTheActiveCabsRawZero() {
        var t = new TrainCircuitSystem(null);
        var front = t.registerCab(CAB, "front");
        var rear = t.registerCab(OTHER, "rear");
        var monitor = t.registerMonitor(A, "LKJ");
        t.selectCab(CAB);
        t.setTractionMode(TractionMode.NATIVE);
        var power = new CabInput(FORWARD, .625, 0, 0, false);
        front.submit(power);
        rear.submit(CabInput.idle());
        t.observeSpeed(.3);
        monitor.drive(new MonitorOutput(true, 1, true, true));
        assertTrue(t.resolve().emergency());
        front.submit(CabInput.idle());
        assertTrue(t.resolve().emergency());
        front.submit(power);
        monitor.drive(MonitorOutput.clear());
        t.observeSpeed(0);
        var stopped = t.resolve();
        assertFalse(stopped.emergency());
        assertEquals(0, stopped.command().brake());
        assertTrue(stopped.tractionBlocked());
        assertEquals(0, stopped.command().traction());
        assertTrue(t.tractionResetRequired());
        assertEquals(0, CreateDriveAdapter.constrainNative(.1, 0, .05, stopped));
        t.resetEmergency();
        front.submit(new CabInput(NEUTRAL, .625, 0, 0, false));
        assertTrue(t.resolve().tractionBlocked());
        front.submit(power);
        t.releaseCab();
        assertTrue(t.resolve().tractionBlocked());
        t.selectCab(OTHER);
        rear.submit(new CabInput(REVERSE, .5, 0, 0, false));
        assertTrue(t.resolve().tractionBlocked());
        rear.submit(new CabInput(REVERSE, 0, .25, 0, false));
        assertEquals(.25, t.resolve().command().brakeI());
        assertFalse(t.tractionResetRequired());
        rear.submit(new CabInput(REVERSE, .5, 0, 0, false));
        assertEquals(-.5, t.resolve().command().signedTraction());
    }

    @Test
    void waitingForZeroSurvivesReloadAndDoesNotUseADefaultIdleInput() {
        var t = new TrainCircuitSystem(null);
        var power = new CabInput(FORWARD, .5, 0, 0, false);
        t.registerCab(CAB, "front").submit(power);
        t.selectCab(CAB);
        var monitor = t.registerMonitor(A, "LKJ");
        monitor.drive(new MonitorOutput(true, 1, true, true));
        t.resolve();
        monitor.drive(MonitorOutput.clear());
        t.observeSpeed(0);
        assertTrue(t.resolve().tractionBlocked());
        var saved = new CompoundTag();
        t.write(saved);
        var restored = new TrainCircuitSystem(null);
        restored.read(saved);
        var replacement = restored.registerCab(CAB, "front");
        assertTrue(restored.resolve().tractionBlocked());
        replacement.submit(power);
        assertTrue(restored.resolve().tractionBlocked());
        replacement.submit(CabInput.idle());
        assertFalse(restored.resolve().tractionBlocked());
        replacement.submit(power);
        assertEquals(.5, restored.resolve().command().traction());
    }

    @Test
    void onlyOneUnambiguousMasterCanRearmTheConsist() {
        var t = new TrainCircuitSystem(null);
        var train = UUID.randomUUID();
        var a = new TrainDeviceLocation(train, 0, UUID.randomUUID(), net.minecraft.core.BlockPos.ZERO);
        var b = new TrainDeviceLocation(train, 1, UUID.randomUUID(), net.minecraft.core.BlockPos.ZERO);
        var monitor = t.registerMonitor(a, A, "LKJ");
        var cab = t.registerCab(b, CAB, "master");
        var other = t.registerCab(a, OTHER, "standby");
        cab.submit(new CabInput(FORWARD, 1, 0, 0, false));
        t.selectCab(b, CAB);
        monitor.drive(new MonitorOutput(true, 1, true, true));
        assertTrue(t.resolve().emergency());
        monitor.drive(MonitorOutput.clear());
        t.observeSpeed(a, 0);
        assertEquals(0, t.resolve().command().traction());
        t.selectCab(a, OTHER);
        other.submit(CabInput.idle());
        cab.submit(CabInput.idle());
        t.resolve();
        assertTrue(t.tractionResetRequired());
        t.releaseCab(a);
        cab.submit(new CabInput(FORWARD, 1, 0, 0, false));
        assertTrue(t.resolve().tractionBlocked());
        cab.submit(CabInput.idle());
        assertFalse(t.resolve().tractionBlocked());
        cab.submit(new CabInput(FORWARD, 1, 0, 0, false));
        assertEquals(1, t.resolve().command().traction());
    }

    @Test
    void bypassedTripDoesNotRequireHandleResetAndZeroAtStopAlreadySuffices() {
        var t = new TrainCircuitSystem(null);
        var cab = t.registerCab(CAB, "front");
        t.selectCab(CAB);
        var monitor = t.registerMonitor(A, "LKJ");
        t.setBypassed(A, true);
        t.observeSpeed(0);
        cab.submit(new CabInput(FORWARD, 1, 0, 0, false));
        monitor.drive(new MonitorOutput(true, 1, true, true));
        assertFalse(t.resolve().emergency());
        monitor.drive(MonitorOutput.clear());
        assertEquals(1, t.resolve().command().traction());
        assertFalse(t.tractionResetRequired());
        t.setBypassed(A, false);
        monitor.drive(new MonitorOutput(true, 1, true, true));
        assertTrue(t.resolve().emergency());
        cab.submit(CabInput.idle());
        monitor.drive(MonitorOutput.clear());
        assertFalse(t.resolve().tractionBlocked());
        cab.submit(new CabInput(FORWARD, 1, 0, 0, false));
        assertEquals(1, t.resolve().command().traction());
    }

    @Test
    void automaticTripNeedsWithdrawalAndStandstillAndDoesNotResetAnotherSource() {
        var t = new TrainCircuitSystem(null);
        var monitor = t.registerMonitor(A, "automatic");
        var other = t.registerMonitor(B, "fault");
        var cab = t.registerCab(CAB, "front");
        cab.submit(new CabInput(FORWARD, 0, 0, .35, false));
        t.selectCab(CAB);
        monitor.drive(new MonitorOutput(true, 1, true, true));
        t.observeSpeed(0);
        assertTrue(t.resolve().emergency());
        t.observeSpeed(.1);
        monitor.drive(MonitorOutput.clear());
        assertTrue(t.resolve().emergency());
        t.observeSpeed(Double.NaN);
        assertTrue(t.resolve().emergency());
        other.drive(new MonitorOutput(true, 1, true));
        t.resolve();
        other.drive(MonitorOutput.clear());
        t.observeSpeed(0);
        assertTrue(t.resolve().emergency());
        assertEquals(List.of(B), t.resolution().activeMonitors());
        t.resetEmergency();
        assertFalse(t.resolve().emergency());
        assertEquals(.35, t.resolution().command().brakeD());
    }

    @Test
    void automaticTripSurvivesReloadButCannotReleaseAnEarlierFault() {
        var t = new TrainCircuitSystem(null);
        var a = t.registerMonitor(A, "automatic");
        a.drive(new MonitorOutput(true, 1, true, true));
        assertTrue(t.resolve().emergency());
        var tag = new CompoundTag();
        t.write(tag);
        var restored = new TrainCircuitSystem(null);
        restored.read(tag);
        var next = restored.registerMonitor(A, "automatic");
        next.drive(MonitorOutput.clear());
        restored.observeSpeed(.01);
        assertTrue(restored.resolve().emergency());
        restored.observeSpeed(0);
        assertFalse(restored.resolve().emergency());
        next.drive(new MonitorOutput(true, 1, true));
        restored.resolve();
        next.drive(new MonitorOutput(true, 1, true, true));
        restored.resolve();
        next.drive(MonitorOutput.clear());
        assertTrue(restored.resolve().emergency());
    }

    @Test
    void registrationDoesNotTakeControlAndBothBrakeHandlesSurvive() {
        var t = new TrainCircuitSystem(null);
        t.registerCab(CAB, "front").submit(new CabInput(FORWARD, .8, .2, .3, false));
        assertFalse(t.resolve().controlled());
        t.selectCab(CAB);
        var command = t.resolve().command();
        assertEquals(.2, command.brakeI());
        assertEquals(.3, command.brakeD());
        assertEquals(0, command.traction());
        assertEquals(.3, command.brake());
    }

    @Test
    void outputsBelongToSourcesAndBypassNeverClearsOtherDevices() {
        var t = new TrainCircuitSystem(null);
        var cab = t.registerCab(CAB, "front");
        cab.submit(new CabInput(FORWARD, 1, 0, .1, false));
        t.selectCab(CAB);
        var a = t.registerMonitor(A, "A");
        var b = t.registerMonitor(B, "B");
        a.drive(new MonitorOutput(true, .4, false));
        b.drive(new MonitorOutput(false, .7, false));
        assertEquals(.7, t.resolve().command().brakeD());
        t.setBypassed(B, true);
        assertEquals(.4, t.resolve().command().brakeD());
        a.drive(MonitorOutput.clear());
        assertEquals(.1, t.resolve().command().brakeD());
        t.setBypassed(B, false);
        assertEquals(.7, t.resolve().command().brakeD());
        b.close();
        assertEquals(1, t.resolve().command().brakeD());
        assertFalse(
                t.devices().stream()
                        .filter(d -> d.id().equals(B))
                        .findFirst()
                        .orElseThrow()
                        .connected());
        t.observeSpeed(0);
        cab.submit(new CabInput(FORWARD, 0, 0, .1, false));
        t.resetEmergency();
        assertEquals(.1, t.resolve().command().brakeD());
    }

    @Test
    void selectedCabIsExplicitAndStaleConnectionsCannotDriveReplacement() {
        var t = new TrainCircuitSystem(null);
        var first = t.registerCab(CAB, "front");
        first.submit(new CabInput(FORWARD, .5, 0, 0, false));
        t.selectCab(CAB);
        t.registerCab(OTHER, "rear").submit(new CabInput(REVERSE, 1, 0, 0, false));
        assertEquals(.5, t.resolve().command().signedTraction());
        t.selectCab(OTHER);
        assertEquals(-1, t.resolve().command().signedTraction());
        first.close();
        var replacement = t.registerCab(CAB, "front");
        first.submit(new CabInput(FORWARD, 1, 0, 0, false));
        t.selectCab(CAB);
        assertEquals(0, t.resolve().command().traction());
        replacement.close();
        assertTrue(t.resolve().controlled());
        assertEquals(TractionMode.LATTICE, t.resolution().mode());
        assertEquals(0, t.resolution().command().traction());
    }

    @Test
    void emergencyResetRequiresStoppedAndSourceWithdrawnAndBypassIsIndependent() {
        var t = new TrainCircuitSystem(null);
        var a = t.registerMonitor(A, "A");
        var b = t.registerMonitor(B, "B");
        a.drive(new MonitorOutput(false, 0, true));
        b.drive(new MonitorOutput(false, .4, false));
        assertTrue(t.resolve().emergency());
        a.drive(MonitorOutput.clear());
        t.observeSpeed(.2);
        t.resetEmergency();
        assertTrue(t.resolve().emergency());
        t.setBypassed(A, true);
        assertFalse(t.resolve().emergency());
        assertEquals(.4, t.resolution().command().brakeD());
        t.setBypassed(A, false);
        assertTrue(t.resolve().emergency());
        t.observeSpeed(0);
        t.resetEmergency();
        assertFalse(t.resolve().emergency());
        a.drive(new MonitorOutput(false, 0, true));
        t.resolve();
        t.resetEmergency();
        assertTrue(t.resolve().emergency());
    }

    @Test
    void nativeModeKeepsConstraintsAndUncontrolledNativeIsUnchanged() {
        var t = new TrainCircuitSystem(null);
        t.setTractionMode(TractionMode.NATIVE);
        assertEquals(.7, CreateDriveAdapter.constrainNative(.7, .5, .1, t.resolve()));
        t.registerCab(CAB, "front").submit(new CabInput(REVERSE, 1, 0, 0, false));
        t.selectCab(CAB);
        assertEquals(.7, CreateDriveAdapter.constrainNative(.7, .5, .1, t.resolve()));
        t.registerMonitor(A, "monitor").drive(new MonitorOutput(true, .5, false));
        var resolved = t.resolve();
        assertEquals(TractionMode.NATIVE, resolved.mode());
        assertEquals(.45, CreateDriveAdapter.constrainNative(.7, .5, .1, resolved), 1e-12);
        assertEquals(-.45, CreateDriveAdapter.constrainNative(-.7, -.5, .1, resolved), 1e-12);
        assertEquals(0, CreateDriveAdapter.constrainNative(.7, 0, .1, resolved));
        t.setBypassed(A, true);
        assertEquals(.7, CreateDriveAdapter.constrainNative(.7, .5, .1, t.resolve()));
    }

    @Test
    void settingsRoundTripDoesNotPersistStaleHandleInputs() {
        var t = new TrainCircuitSystem(null);
        t.registerCab(CAB, "front").submit(new CabInput(FORWARD, 1, 0, 0, false));
        t.selectCab(CAB);
        t.registerMonitor(A, "A").drive(new MonitorOutput(false, 0, true));
        t.resolve();
        t.setBypassed(A, true);
        t.setTractionMode(TractionMode.NATIVE);
        var tag = new CompoundTag();
        t.write(tag);
        var loaded = new TrainCircuitSystem(null);
        loaded.read(tag);
        assertTrue(loaded.resolve().controlled());
        loaded.registerCab(CAB, "front");
        loaded.registerMonitor(A, "A");
        assertTrue(loaded.resolve().controlled());
        assertEquals(0, loaded.resolution().command().traction());
        assertEquals(TractionMode.NATIVE, loaded.tractionMode());
        loaded.setBypassed(A, false);
        assertTrue(loaded.resolve().emergency());
    }

    @Test
    void phasesFinishBeforeResolutionAndLegacySpeedWritersCannotBypass() {
        var manager = new TrainDeviceManager(null);
        var location =
                new cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation(
                        UUID.randomUUID(), 0, UUID.randomUUID(), net.minecraft.core.BlockPos.ZERO);
        var cab = manager.circuit().registerCab(location, CAB, "front");
        manager.circuit().selectCab(location, CAB);
        var monitor = manager.circuit().registerMonitor(location, A, "monitor");
        var sensor =
                manager.security()
                        .register(
                                location,
                                B,
                                new cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem
                                        .Capability(
                                        "sensor", TrainSignalProvider.Input::unavailable));
        var receiver =
                manager.security()
                        .register(
                                location,
                                UUID.randomUUID(),
                                cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem
                                        .Capability.endpoint("receiver"));
        manager.security().selectProvider(location, B);
        var order = new ArrayList<String>();
        double[] speed = {Double.NaN};
        receiver.subscribe(
                cn.kycraft.lattice.create.content.train.security.TrainInputEvents.SPEED,
                m -> {
                    speed[0] = m.payload().metersPerSecond();
                    order.add("delivery");
                });
        var type =
                TrainDeviceSystemType.of(
                        ResourceLocation.fromNamespaceAndPath(
                                "lattice_test",
                                "phase_" + UUID.randomUUID().toString().replace("-", "")),
                        m ->
                                new TrainDeviceSystem(m) {
                                    int tick;

                                    @Override
                                    public void updateInputs(Level level) {
                                        order.add("input");
                                        cab.submit(new CabInput(FORWARD, 1, 0, 0, false));
                                        sensor.emit(
                                                cn.kycraft.lattice.create.content.train.security
                                                        .TrainInputEvents.SPEED,
                                                new cn.kycraft.lattice.create.content.train.security
                                                        .TrainInputEvents.Speed(25),
                                                ++tick);
                                    }

                                    @Override
                                    public void updateMonitors(Level level) {
                                        order.add("monitor");
                                        assertEquals(25, speed[0]);
                                        monitor.drive(new MonitorOutput(true, .6, false));
                                    }

                                    @Override
                                    public Optional<Double> beforeSpeed() {
                                        throw new AssertionError("Controlled speed bypass");
                                    }
                                });
        TrainDeviceRegistry.register(type.id(), type);
        manager.getOrCreateSystem(type);
        manager.prepareControl(null, 1);
        assertEquals(List.of("input", "delivery", "monitor"), order);
        assertEquals(.6, manager.circuit().resolution().command().brakeD());
        assertTrue(manager.beforeSpeed().isEmpty());
        manager.prepareControl(null, 1);
        assertEquals(3, order.size());
        manager.prepareControl(null, 2);
        assertEquals(6, order.size());
    }

    @Test
    void declaredBasicVehicleStartsWithoutEquipmentReportsAndReportsOverrideIt() {
        var dynamics = new TrainDynamicsSystem(null);
        var id = UUID.randomUUID();
        var power = new CabCommand(FORWARD, 1d, 0d, 0d);
        assertTrue(dynamics.stepWithBasicVehicle(1, List.of(id), power, 0).orElseThrow() > 0);
        assertEquals(TrainDynamicsSystem.EquipmentSource.BASIC, dynamics.equipmentSource());
        dynamics.report(
                id,
                new TrainDynamicsSystem.CarEquipment(
                        50_000, List.of(new TrainDynamicsSystem.Axle(0, 0)), 0, 0));
        assertEquals(0, dynamics.stepWithBasicVehicle(2, List.of(id), power, 0).orElseThrow());
        assertEquals(TrainDynamicsSystem.EquipmentSource.REPORTED, dynamics.equipmentSource());
    }

    @Test
    void profileCanAddConstraintsButCannotClearMonitorOrCabBrake() {
        var id =
                ResourceLocation.fromNamespaceAndPath(
                        "lattice_test", "profile_" + UUID.randomUUID().toString().replace("-", ""));
        TrainCircuitProfiles.register(id, (cab, monitors) -> new MonitorOutput(false, .2, false));
        var t = new TrainCircuitSystem(null);
        t.selectProfile(id);
        t.registerCab(CAB, "front").submit(new CabInput(FORWARD, 1, .3, .4, false));
        t.selectCab(CAB);
        t.registerMonitor(A, "monitor").drive(new MonitorOutput(false, .8, false));
        assertEquals(.8, t.resolve().command().brakeD());
        assertEquals(.3, t.resolution().command().brakeI());
        assertEquals(0, t.resolution().command().traction());
    }

    @Test
    void missingOrBypassedMasterNeverChangesSelectedTractionMode() {
        var t = new TrainCircuitSystem(null);
        t.registerCab(CAB, "front").submit(new CabInput(FORWARD, 1, 0, 0, false));
        t.selectCab(CAB);
        t.setBypassed(CAB, true);
        assertTrue(t.resolve().controlled());
        assertEquals(TractionMode.LATTICE, t.resolution().mode());
        assertEquals(0, t.resolution().command().traction());
        t.releaseCab();
        assertEquals(TractionMode.LATTICE, t.resolve().mode());
        t.setTractionMode(TractionMode.NATIVE);
        assertEquals(TractionMode.NATIVE, t.resolve().mode());
    }

    @Test
    void offlineProtectionSurvivesSaveAndReconnectUntilStoppedReset() {
        var t = new TrainCircuitSystem(null);
        var port = t.registerMonitor(A, "monitor");
        port.drive(new MonitorOutput(false, .4, false));
        t.resolve();
        port.close();
        var tag = new CompoundTag();
        t.write(tag);
        var loaded = new TrainCircuitSystem(null);
        loaded.read(tag);
        assertTrue(loaded.resolve().emergency());
        loaded.registerMonitor(A, "monitor").drive(MonitorOutput.clear());
        assertTrue(loaded.resolve().emergency());
        loaded.observeSpeed(0);
        loaded.resetEmergency();
        assertFalse(loaded.resolve().emergency());
    }

    @Test
    void monitorCanConstrainOriginalTrainWithoutAnySelectedCab() {
        var t = new TrainCircuitSystem(null);
        t.registerMonitor(A, "monitor").drive(new MonitorOutput(true, 0, false));
        var result = t.resolve();
        assertTrue(result.controlled());
        assertEquals(TractionMode.LATTICE, result.mode());
        assertEquals(.3, CreateDriveAdapter.constrainNative(.6, .3, .1, result));
    }
}

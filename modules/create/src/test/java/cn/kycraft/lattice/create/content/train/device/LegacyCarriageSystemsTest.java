package cn.kycraft.lattice.create.content.train.device;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.create.compat.createconsist.CarriageDeviceState;
import cn.kycraft.lattice.create.compat.drive.NativeTdsCarrier;
import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;
import cn.kycraft.lattice.create.content.train.security.TrainSignalProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

class LegacyCarriageSystemsTest {
    private final UUID carId = UUID.randomUUID();
    private final UUID sensor = UUID.randomUUID();

    private static CompoundTag row(UUID id) {
        var row = new CompoundTag();
        row.putUUID("CarriageId", id);
        return row;
    }

    private static ListTag list(Tag... entries) {
        var result = new ListTag();
        for (var entry : entries) result.add(entry);
        return result;
    }

    private static CompoundTag table(CompoundTag... entries) {
        var table = new CompoundTag();
        table.putInt("TrainDeviceSystemsFormat", 1);
        table.put("TrainDeviceSystems", list(entries));
        return table;
    }

    private static CompoundTag entry(TrainDeviceSystemType<?> type, CompoundTag... rows) {
        var entry = new CompoundTag();
        entry.putString("Type", type.id().toString());
        entry.putInt("SchemaVersion", 1);
        var data = new CompoundTag();
        data.put("Carriages", list(rows));
        entry.put("Data", data);
        return entry;
    }

    private static ListTag savedViews(TrainDeviceManager manager) {
        var saved = new CompoundTag();
        manager.write(saved);
        var entries = saved.getList("TrainDeviceSystems", Tag.TAG_COMPOUND);
        entries.removeIf(item -> {
            String type = ((CompoundTag) item).getString("Type");
            return !type.equals("lattice:train_circuit") && !type.equals("lattice:train_security");
        });
        return entries;
    }

    private CompoundTag circuit() {
        var circuit = row(carId);
        circuit.putString("TractionMode", "NATIVE");
        var monitor = new CompoundTag();
        monitor.putUUID("Id", UUID.randomUUID());
        monitor.putString("Role", "MONITOR");
        monitor.putBoolean("Emergency", true);
        circuit.put("Devices", list(monitor));
        return entry(TrainCircuitSystem.TYPE, circuit);
    }

    private CompoundTag security() {
        var security = row(carId);
        security.putUUID("Selected", sensor);
        security.put("Bypassed", list(StringTag.valueOf(sensor.toString())));
        return entry(TrainSecuritySystem.TYPE, security);
    }

    private TrainDeviceManager manager() {
        return TrainDeviceManager.getManager(NativeTdsCarrier.create(carId, UUID.randomUUID()));
    }

    private static CarriageDeviceState.Store store(TrainDeviceManager manager) {
        return ((CarriageDeviceState) manager.getTrain().carriages.getFirst()).lattice$deviceState();
    }

    private void assertRecovered(TrainDeviceManager manager) {
        var car = manager.findCarriage(carId);
        assertEquals(TrainCircuitSystem.TractionMode.NATIVE, car.circuit().tractionMode());
        assertTrue(car.circuit().resolution().emergency());
        var at = car.location(BlockPos.ZERO);
        car.security().register(at, sensor,
                new TrainSecuritySystem.Capability("sensor", TrainSignalProvider.Input::unavailable));
        var provider = car.security().providers(at).getFirst();
        assertTrue(provider.selected());
        assertTrue(provider.bypassed());
        assertTrue(savedViews(manager).isEmpty());
    }

    @Test void restoresTheOnlyCopiesBeforeOrAfterThePhysicalManagerIsIndexed() {
        for (boolean indexed : new boolean[]{false, true}) {
            var manager = manager();
            if (indexed) assertNotNull(manager.findCarriage(carId));
            var original = table(circuit(), security());
            var before = original.copy();
            manager.read(original);
            assertEquals(before, original);
            assertRecovered(manager);
            var reloaded = manager();
            store(reloaded).read(store(manager).write());
            assertRecovered(reloaded);
        }
    }

    @Test void eachPhysicalSlotWinsIndependentlyEvenWhenExplicitlyEmpty() {
        var manager = manager();
        var local = new CompoundTag();
        local.put("Circuit", new CompoundTag());
        store(manager).read(local);
        manager.read(table(circuit(), security()));
        var car = manager.findCarriage(carId);
        assertEquals(TrainCircuitSystem.TractionMode.LATTICE, car.circuit().tractionMode());
        assertFalse(car.circuit().resolution().emergency());
        assertEquals(sensor, car.store().write().getCompound("Security").getUUID("Selected"));
        assertTrue(savedViews(manager).isEmpty());
    }

    @Test void unknownVersionsAndAmbiguousRowsSurviveWithoutRestoringDefaultsOverThem() {
        var manager = manager();
        var circuit = circuit();
        var security = security();
        circuit.putInt("SchemaVersion", 123);
        security.putInt("SchemaVersion", 123);
        var duplicates = entry(TrainCircuitSystem.TYPE, row(carId), row(carId));
        for (var original : new CompoundTag[]{table(circuit, security), table(duplicates), table(circuit(), circuit())}) {
            manager.read(original);
            assertEquals(original.get("TrainDeviceSystems"), savedViews(manager));
        }
    }

    @Test void onlyTheMatchedRowsLeaveTheTrainTable() {
        var manager = manager();
        var missing = row(UUID.randomUUID());
        var invalid = row(carId);
        invalid.put("Bypassed", list(StringTag.valueOf("broken")));
        var good = circuit();
        good.getCompound("Data").getList("Carriages", Tag.TAG_COMPOUND).add(missing);
        var malformed = entry(TrainSecuritySystem.TYPE, invalid);
        manager.read(table(good, malformed));
        assertTrue(manager.findCarriage(carId).circuit().resolution().emergency());
        assertEquals(list(entry(TrainCircuitSystem.TYPE, missing), malformed), savedViews(manager));
    }
}

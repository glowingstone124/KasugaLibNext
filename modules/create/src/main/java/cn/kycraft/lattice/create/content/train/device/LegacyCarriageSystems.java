package cn.kycraft.lattice.create.content.train.device;

import cn.kycraft.lattice.create.compat.createconsist.CarriageDeviceState;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import com.simibubi.create.content.trains.entity.Train;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.HashMap;
import java.util.HashSet;
import java.util.UUID;

/** Splits the former train-wide circuit and security tables into physical carriage slots. */
final class LegacyCarriageSystems {
    private LegacyCarriageSystems() {}

    // The caller owns a copy. Remove imported rows and keep unmatched rows in their original envelope.
    static boolean retainAfterRestore(Train train, TrainDeviceSystemType<?> type, CompoundTag raw) {
        if (raw.contains("SchemaVersion") && !raw.contains("SchemaVersion", Tag.TAG_INT)) return true;
        int version = raw.getInt("SchemaVersion");
        // Only the old flat (0) and wrapped (1) layouts carry these physical slot payloads.
        if (version < 0 || version > 1) return true;
        var data = raw.contains("Data") ? raw.getCompound("Data") : raw;
        if (!(data.get("Carriages") instanceof ListTag rows)) return true;
        if (rows.isEmpty()) return data.size() > 1;
        if (rows.getElementType() != Tag.TAG_COMPOUND) return true;

        var stores = new HashMap<UUID, CarriageDeviceState.Store>();
        var ambiguous = new HashSet<UUID>();
        for (var car : train.carriages) {
            var id = TrainAssemblies.identity(car);
            if (id == null || car.train != null && car.train != train) continue;
            if (stores.put(id, ((CarriageDeviceState) car).lattice$deviceState()) != null)
                ambiguous.add(id);
        }
        var seen = new HashSet<UUID>();
        for (Tag item : rows) {
            var row = (CompoundTag) item;
            if (row.hasUUID("CarriageId") && !seen.add(row.getUUID("CarriageId")))
                ambiguous.add(row.getUUID("CarriageId"));
        }

        boolean circuit = type == TrainCircuitSystem.TYPE;
        var remaining = new ListTag();
        for (Tag item : rows) {
            var row = (CompoundTag) item;
            UUID id = row.hasUUID("CarriageId") ? row.getUUID("CarriageId") : null;
            var store = stores.get(id);
            if (store == null || ambiguous.contains(id) || !readable(row, circuit)) {
                remaining.add(row);
                continue;
            }
            store.restoreIfMissing(circuit ? "Circuit" : "Security", row, car -> {
                var single = new ListTag();
                single.add(row);
                var payload = new CompoundTag();
                payload.put("Carriages", single);
                TrainDeviceSystem system = circuit ? car.circuit() : car.security();
                system.readData(payload, version);
            });
        }
        if (remaining.isEmpty()) return false;
        data.put("Carriages", remaining);
        return true;
    }

    private static boolean readable(CompoundTag row, boolean circuit) {
        String selection = circuit ? "SelectedCab" : "Selected";
        if (row.contains(selection) && !row.hasUUID(selection)) return false;
        if (circuit && row.contains("TractionMode") && !row.contains("TractionMode", Tag.TAG_STRING))
            return false;
        Tag settings = row.get(circuit ? "Devices" : "Bypassed");
        if (settings == null) return true;
        if (!(settings instanceof ListTag list)) return false;
        for (Tag entry : list) {
            if (circuit) {
                if (!(entry instanceof CompoundTag device) || !device.hasUUID("Id")) return false;
            } else {
                if (entry.getId() != Tag.TAG_STRING) return false;
                try {
                    UUID.fromString(entry.getAsString());
                } catch (IllegalArgumentException invalid) {
                    return false;
                }
            }
        }
        return true;
    }
}

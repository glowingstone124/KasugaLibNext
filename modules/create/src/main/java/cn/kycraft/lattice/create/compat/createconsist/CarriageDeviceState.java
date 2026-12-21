package cn.kycraft.lattice.create.compat.createconsist;

import cn.kycraft.lattice.create.content.train.device.CarriageDeviceManager;

import net.minecraft.nbt.CompoundTag;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/** State is owned by the physical Carriage and travels with it, never by a global train table. */
public interface CarriageDeviceState {
    Store lattice$deviceState();

    /**
     * Exchange a live store, including subscriptions and runtime items, when a native mirror
     * changes.
     */
    Store lattice$replaceDeviceState(Store next);

    static void transfer(CarriageDeviceState from, CarriageDeviceState to) {
        if (from == to) return;
        var moving = from.lattice$replaceDeviceState(new Store());
        to.lattice$replaceDeviceState(moving);
    }

    final class Store {
        private CarriageDeviceManager manager;

        public CarriageDeviceManager manager(Supplier<CarriageDeviceManager> factory) {
            if (manager == null) manager = factory.get();
            return manager;
        }

        public boolean owns(CarriageDeviceManager cds) {
            return manager == cds;
        }

        private final Map<String, Object> runtime = new HashMap<>();
        private final Map<String, Supplier<CompoundTag>> writers = new HashMap<>();
        private CompoundTag saved = new CompoundTag();

        @SuppressWarnings("unchecked")
        public <T> T get(String key, Supplier<T> factory) {
            return (T) runtime.computeIfAbsent(key, k -> factory.get());
        }

        public CompoundTag saved(String key) {
            return saved.getCompound(key).copy();
        }

        public void persist(String key, Supplier<CompoundTag> writer) {
            writers.put(key, writer);
        }

        public void remove(String key) {
            runtime.remove(key);
            writers.remove(key);
            saved.remove(key);
        }

        public CompoundTag write() {
            CompoundTag result = saved.copy();
            writers.forEach((k, v) -> result.put(k, v.get()));
            return result;
        }

        public void read(CompoundTag tag) {
            manager = null;
            runtime.clear();
            writers.clear();
            saved = tag.copy();
        }
    }
}

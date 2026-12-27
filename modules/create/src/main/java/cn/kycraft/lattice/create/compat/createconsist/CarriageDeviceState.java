package cn.kycraft.lattice.create.compat.createconsist;

import cn.kycraft.lattice.create.content.train.device.CarriageDeviceManager;

import net.minecraft.nbt.CompoundTag;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** State is owned by the physical Carriage and travels with it, never by a global train table. */
public interface CarriageDeviceState {
    /**
     * Retrieves the live store attached to this physical carriage; it is not a serialized copy.
     *
     * @return the currently attached store
     */
    Store lattice$deviceState();

    /**
     * Exchange a live store, including subscriptions and runtime items, when a native mirror
     * changes.
     *
     * @param next store to install
     * @return the previously attached store
     */
    Store lattice$replaceDeviceState(Store next);

    /**
     * Moves the source's existing store by reference, not by serializing it. The source gets a fresh
     * empty store and the destination's former store is displaced. Passing the same object leaves it
     * unchanged.
     *
     * @param from old physical carrier
     * @param to replacement physical carrier
     */
    static void transfer(CarriageDeviceState from, CarriageDeviceState to) {
        if (from == to) return;
        var moving = from.lattice$replaceDeviceState(new Store());
        to.lattice$replaceDeviceState(moving);
    }

    /**
     * Retains the manager, keyed runtime objects, save callbacks and loaded NBT for one physical
     * carriage. Moving this store preserves its live objects; reading a save resets them.
     */
    final class Store {
        private CarriageDeviceManager manager;

        /**
         * Returns the cached manager or asks the supplier for one. No manager is retained if the supplier
         * returns null.
         *
         * @param factory supplier used only while this store has no manager
         * @return the cached or newly supplied manager
         */
        public CarriageDeviceManager manager(Supplier<CarriageDeviceManager> factory) {
            if (manager == null) manager = factory.get();
            return manager;
        }

        /**
         * Compares the supplied reference with this store's current manager, without constructing one.
         *
         * @param cds manager reference to test
         * @return true if the two references are identical
         */
        public boolean owns(CarriageDeviceManager cds) {
            return manager == cds;
        }

        private final Map<String, Object> runtime = new HashMap<>();
        private final Map<String, Supplier<CompoundTag>> writers = new HashMap<>();
        private CompoundTag saved = new CompoundTag();

        /**
         * Obtains an in-memory value by key and invokes the factory only when no value is present. Callers
         * sharing a key must agree on its type; a null result leaves the key absent.
         *
         * @param <T> type of the value stored under this key
         * @param key runtime slot independent of the saved NBT
         * @param factory factory for an empty slot
         * @return the cached or newly produced value
         */
        @SuppressWarnings("unchecked")
        public <T> T get(String key, Supplier<T> factory) {
            return (T) runtime.computeIfAbsent(key, k -> factory.get());
        }

        /**
         * Copies the loaded subcompound for a key; later modifications to the returned compound do not
         * change the store.
         *
         * @param key saved entry key
         * @return a new copy, or an empty compound if the key has no compound value
         */
        public CompoundTag saved(String key) {
            return saved.getCompound(key).copy();
        }

        /**
         * Imports a missing slot when loading an older save. A local entry, even an empty one,
         * always wins. If the manager already exists, update its live slot before committing
         * the copy. A failed callback leaves the saved slot untouched.
         *
         * @param key physical store slot
         * @param value validated state to copy
         * @param restoreLive loader for a manager initialized before the train was read
         */
        public void restoreIfMissing(String key, CompoundTag value, Consumer<CarriageDeviceManager> restoreLive) {
            if (saved.contains(key)) return;
            if (manager != null) restoreLive.accept(manager);
            saved.put(key, value.copy());
        }

        /**
         * Installs or replaces the supplier used to serialize this key. The supplier is called on write,
         * not at registration.
         *
         * @param key entry to serialize
         * @param writer supplier of the compound to insert for this key
         */
        public void persist(String key, Supplier<CompoundTag> writer) {
            writers.put(key, writer);
        }

        /**
         * Forgets the runtime object, writer and saved entry for a key. No close callback is invoked.
         *
         * @param key key to clear
         */
        public void remove(String key) {
            runtime.remove(key);
            writers.remove(key);
            saved.remove(key);
            errors.keySet().removeIf(name -> name.startsWith(key + "/"));
        }

        private final Map<String,String> errors = new LinkedHashMap<>();

        /** Failures of individual subsystems or devices, cleared by a successful retry or removal. */
        public Map<String,String> errors() {
            return Map.copyOf(errors);
        }

        /** Returns whether this operation is still waiting for a successful retry. */
        public boolean failed(String key, String action) {
            return errors.containsKey(key + "/" + action);
        }

        /** Records a failed callback against its owning key and action, or clears it on success. */
        public void failure(String key, String action, RuntimeException cause) {
            String name = key + "/" + action;
            if (cause == null) {
                errors.remove(name);
            } else if (!Objects.equals(errors.put(name, cause.toString()), cause.toString())) {
                com.mojang.logging.LogUtils.getLogger().error("Carriage {} failed {}",
                        manager == null ? "?" : manager.id(), name, cause);
            }
        }

        /** Writes successful devices independently and retains the last full snapshot on failure. */
        public CompoundTag write() {
            for (var entry : Map.copyOf(writers).entrySet()) {
                var key = entry.getKey();
                try {
                    var value = Objects.requireNonNull(entry.getValue().get()).copy();
                    if (writers.get(key) == entry.getValue()) saved.put(key, value);
                    failure(key, "save", null);
                } catch (RuntimeException failure) {
                    failure(key, "save", failure);
                }
            }
            return saved.copy();
        }

        /**
         * Replaces the saved root with a copy. The cached manager, runtime objects and writers are
         * discarded; this is not a live transfer or a request to close them.
         *
         * @param tag saved state to copy
         */
        public void read(CompoundTag tag) {
            manager = null;
            runtime.clear();
            writers.clear();
            errors.clear();
            saved = tag.copy();
        }
    }
}

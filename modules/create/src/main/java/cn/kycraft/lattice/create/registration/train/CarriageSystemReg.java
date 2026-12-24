package cn.kycraft.lattice.create.registration.train;

import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.Function;

/**
 * Factory scoped to a carriage, regardless of which train currently carries it.
 *
 * @param <T> type of system owned by each physical carriage
 */
public final class CarriageSystemReg<T extends CarriageDeviceSystem> {
    private static final Map<ResourceLocation, CarriageSystemReg<?>> TYPES = new LinkedHashMap<>();
    private static final List<CarriageSystemReg<?>> INITIAL = new ArrayList<>();
    private final ResourceLocation id;
    private final Function<CarriageDeviceManager, T> factory;

    private CarriageSystemReg(ResourceLocation id, Function<CarriageDeviceManager, T> factory) {
        this.id = Objects.requireNonNull(id);
        this.factory = Objects.requireNonNull(factory);
    }

    /**
     * Defines a descriptor without registering it or creating a system.
     *
     * @param <T> carriage system type
     * @param key registration and save identifier
     * @param factory factory receiving the carriage manager
     * @return an unregistered descriptor
     */
    public static <T extends CarriageDeviceSystem> CarriageSystemReg<T> create(
            ResourceLocation key, Function<CarriageDeviceManager, T> factory) {
        return new CarriageSystemReg<>(key, factory);
    }

    /**
     * Returns the identifier also used as this system's key in the carriage store.
     *
     * @return registration and save identifier
     */
    public ResourceLocation id() {
        return id;
    }

    /**
     * Registers this exact descriptor under its ID. Requesting initial installation also adds it to
     * the ordered list used when a carriage manager initializes.
     *
     * @param initial whether to include this descriptor in the initial installation list
     * @throws IllegalArgumentException if the ID is already registered, including by this descriptor
     */
    public void register(boolean initial) {
        synchronized (TYPES) {
            if (TYPES.putIfAbsent(id, this) != null)
                throw new IllegalArgumentException("Duplicate carriage system " + id);
            if (initial) INITIAL.add(this);
        }
    }

    /**
     * Returns a read-only view of the initial descriptor list. Later registrations are visible through
     * the same view.
     *
     * @return initial descriptors in registration order
     */
    public static List<CarriageSystemReg<?>> initial() {
        return Collections.unmodifiableList(INITIAL);
    }

    /**
     * Calls the factory for this descriptor directly. The descriptor must be the one registered at its
     * ID; this call does not cache or load a system in the carriage manager.
     *
     * @param manager manager passed to the factory
     * @return the non-null factory result
     * @throws IllegalStateException if this descriptor is not registered under its ID
     * @throws NullPointerException if the factory returns null
     */
    public T instantiate(CarriageDeviceManager manager) {
        if (TYPES.get(id) != this)
            throw new IllegalStateException("Unregistered carriage system " + id);
        return Objects.requireNonNull(factory.apply(manager));
    }

    /**
     * Gets the carriage-owned instance, creating it and restoring its saved state through the manager
     * on first use.
     *
     * @param manager owning physical carriage manager
     * @return the instance installed for this descriptor on that carriage
     */
    public T get(CarriageDeviceManager manager) {
        return manager.getOrCreateSystem(this);
    }
}

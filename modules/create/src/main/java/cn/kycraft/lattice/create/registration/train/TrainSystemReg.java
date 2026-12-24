package cn.kycraft.lattice.create.registration.train;

import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.resources.ResourceLocation;

import java.util.function.Function;

/**
 * Register once at setup. Devices can refer to a system without registering it again.
 *
 * @param <T> train-level system type
 * @param type wrapped train system descriptor
 */
public record TrainSystemReg<T extends TrainDeviceSystem>(TrainDeviceSystemType<T> type) {
    /**
     * Creates a descriptor with the supplied factory and ID. This does not register the descriptor or
     * create a system on any train.
     *
     * @param <T> system produced by the factory
     * @param key ID to use at registration
     * @param factory factory receiving the train device manager
     * @return a wrapper for the new descriptor
     */
    public static <T extends TrainDeviceSystem> TrainSystemReg<T> create(
            ResourceLocation key, Function<TrainDeviceManager, T> factory) {
        return new TrainSystemReg<>(TrainDeviceSystemType.of(key, factory));
    }

    /**
     * Refers to the supplied descriptor without copying it or registering it again.
     *
     * @param <T> train system type
     * @param type descriptor to reuse
     * @return a wrapper containing the same descriptor
     */
    public static <T extends TrainDeviceSystem> TrainSystemReg<T> existing(
            TrainDeviceSystemType<T> type) {
        return new TrainSystemReg<>(type);
    }

    /**
     * Registers the wrapped descriptor under its own ID. This is a setup operation, distinct from
     * obtaining a train's live instance.
     *
     * @param initial whether to include this descriptor in the registry's initial context-device set
     * @throws IllegalArgumentException if the ID or descriptor is already registered
     */
    public void register(boolean initial) {
        TrainDeviceRegistry.register(type.id(), type, initial);
    }

    /**
     * Reuses the manager's system or asks that manager to create it. Creation requires that this exact
     * descriptor is registered; the method does not replace an unreadable saved entry.
     *
     * @param manager manager of the train whose system is needed
     * @return the manager-owned system for the wrapped descriptor
     * @throws IllegalStateException if a new instance would use an unregistered descriptor or replace
     * an unreadable saved entry
     */
    public T get(TrainDeviceManager manager) {
        return manager.getOrCreateSystem(type);
    }
}

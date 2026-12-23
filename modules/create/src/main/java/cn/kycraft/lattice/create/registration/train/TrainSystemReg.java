package cn.kycraft.lattice.create.registration.train;

import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.resources.ResourceLocation;

import java.util.function.Function;

/** Register once at setup. Devices can refer to a system without registering it again. */
public record TrainSystemReg<T extends TrainDeviceSystem>(TrainDeviceSystemType<T> type) {
    public static <T extends TrainDeviceSystem> TrainSystemReg<T> create(
            ResourceLocation key, Function<TrainDeviceManager, T> factory) {
        return new TrainSystemReg<>(TrainDeviceSystemType.of(key, factory));
    }

    public static <T extends TrainDeviceSystem> TrainSystemReg<T> existing(
            TrainDeviceSystemType<T> type) {
        return new TrainSystemReg<>(type);
    }

    public void register(boolean initial) {
        TrainDeviceRegistry.register(type.id(), type, initial);
    }

    public T get(TrainDeviceManager manager) {
        return manager.getOrCreateSystem(type);
    }
}

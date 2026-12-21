package cn.kycraft.lattice.create.registration.train;

import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.Function;

/** Factory scoped to a carriage, regardless of which train currently carries it. */
public final class CarriageSystemReg<T extends CarriageDeviceSystem> {
    private static final Map<ResourceLocation, CarriageSystemReg<?>> TYPES = new LinkedHashMap<>();
    private static final List<CarriageSystemReg<?>> INITIAL = new ArrayList<>();
    private final ResourceLocation id;
    private final Function<CarriageDeviceManager, T> factory;

    private CarriageSystemReg(ResourceLocation id, Function<CarriageDeviceManager, T> factory) {
        this.id = Objects.requireNonNull(id);
        this.factory = Objects.requireNonNull(factory);
    }

    public static <T extends CarriageDeviceSystem> CarriageSystemReg<T> create(
            ResourceLocation key, Function<CarriageDeviceManager, T> factory) {
        return new CarriageSystemReg<>(key, factory);
    }

    public ResourceLocation id() {
        return id;
    }

    public void register(boolean initial) {
        synchronized (TYPES) {
            if (TYPES.putIfAbsent(id, this) != null)
                throw new IllegalArgumentException("Duplicate carriage system " + id);
            if (initial) INITIAL.add(this);
        }
    }

    public static List<CarriageSystemReg<?>> initial() {
        return Collections.unmodifiableList(INITIAL);
    }

    public T instantiate(CarriageDeviceManager manager) {
        if (TYPES.get(id) != this)
            throw new IllegalStateException("Unregistered carriage system " + id);
        return Objects.requireNonNull(factory.apply(manager));
    }

    public T get(CarriageDeviceManager manager) {
        return manager.getOrCreateSystem(this);
    }
}

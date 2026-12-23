package cn.kycraft.lattice.create.registration.train;

import cn.kycraft.lattice.content.equipment.InstalledDevice;
import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import java.util.*;
import java.util.function.*;

/** Carrier-local bindings. Registration declares capabilities, attaching a unit acquires them. */
public final class TrainDeviceReg<D extends InstalledDevice> {
    public record Mount(UUID id, TrainDeviceManager manager, TrainDeviceLocation location) {
        public CarriageDeviceManager carriage() {
            return manager.carriage(location);
        }
    }

    private static final Map<DeviceReg<?>, TrainDeviceReg<?>> REGISTRY = new IdentityHashMap<>();

    public static TrainDeviceReg<?> find(DeviceReg<?> type) {
        return REGISTRY.get(type);
    }

    public TrainDeviceReg<D> register() {
        synchronized (REGISTRY) {
            if (REGISTRY.putIfAbsent(device, this) != null)
                throw new IllegalArgumentException("Duplicate train device " + device.id());
        }
        return this;
    }

    /** Captures the typed runtime once. A carrier can move an instance without re-creating it. */
    public final class Instance {
        private final D runtime;
        private Connection current;

        private Instance(D runtime) {
            this.runtime = Objects.requireNonNull(runtime);
        }

        public D runtime() {
            return runtime;
        }

        public Connection mount(Mount location) {
            if (current != null) current.close();
            current = attach(location, runtime);
            return current;
        }

        public void refresh(Mount location) {
            refresh.accept(location, runtime);
        }

        public void inputs(long tick) {
            inputs.accept(runtime, tick);
        }

        public void monitors(long tick) {
            monitors.accept(runtime, tick);
        }
    }

    public Instance create(UUID id, net.minecraft.nbt.CompoundTag data) {
        return new Instance(device.factory().apply(id, data));
    }

    private BiConsumer<Mount, D> refresh = (mount, device) -> {};
    private ObjLongConsumer<D> inputs = (device, tick) -> {};
    private ObjLongConsumer<D> monitors = (device, tick) -> {};

    public TrainDeviceReg<D> refresh(BiConsumer<Mount, D> refresh) {
        this.refresh = Objects.requireNonNull(refresh);
        return this;
    }

    public TrainDeviceReg<D> inputs(ObjLongConsumer<D> inputs) {
        this.inputs = Objects.requireNonNull(inputs);
        return this;
    }

    public TrainDeviceReg<D> monitors(ObjLongConsumer<D> monitors) {
        this.monitors = Objects.requireNonNull(monitors);
        return this;
    }

    private final List<BiFunction<Mount, D, AutoCloseable>> bindings = new ArrayList<>();
    private final DeviceReg<D> device;

    private TrainDeviceReg(DeviceReg<D> device) {
        this.device = Objects.requireNonNull(device);
    }

    public static <D extends InstalledDevice> TrainDeviceReg<D> bind(DeviceReg<D> device) {
        return new TrainDeviceReg<>(device);
    }

    public DeviceReg<D> device() {
        return device;
    }

    public TrainDeviceReg<D> connect(BiFunction<Mount, D, AutoCloseable> binding) {
        bindings.add(Objects.requireNonNull(binding));
        return this;
    }

    public <C, T extends TrainDeviceSystem & ITrainDeviceRegistration<C>> TrainDeviceReg<D> connect(
            TrainSystemReg<T> system, Function<D, C> capability) {
        return connect(
                (mount, instance) ->
                        system.get(mount.manager())
                                .register(
                                        mount.location(), mount.id(), capability.apply(instance)));
    }

    public <C, T extends CarriageDeviceSystem & ITrainDeviceRegistration<C>>
            TrainDeviceReg<D> connect(CarriageSystemReg<T> system, Function<D, C> capability) {
        return connect(
                (mount, instance) ->
                        system.get(mount.carriage())
                                .register(
                                        mount.location(), mount.id(), capability.apply(instance)));
    }

    public Connection attach(Mount mount, D instance) {
        var active = new Connection();
        try {
            for (var binding : bindings)
                active.parts.add(Objects.requireNonNull(binding.apply(mount, instance)));
            return active;
        } catch (RuntimeException e) {
            try {
                active.close();
            } catch (RuntimeException failure) {
                e.addSuppressed(failure);
            }
            throw e;
        }
    }

    public static final class Connection implements AutoCloseable {
        private final List<AutoCloseable> parts = new ArrayList<>();

        public void close() {
            IllegalStateException failure = null;
            while (!parts.isEmpty()) {
                try {
                    parts.removeLast().close();
                } catch (Exception e) {
                    if (failure == null)
                        failure = new IllegalStateException("Device disconnect failed");
                    failure.addSuppressed(e);
                }
            }
            if (failure != null) throw failure;
        }
    }
}

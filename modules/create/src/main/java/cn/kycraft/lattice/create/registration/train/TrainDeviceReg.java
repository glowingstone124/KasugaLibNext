package cn.kycraft.lattice.create.registration.train;

import cn.kycraft.lattice.content.equipment.InstalledDevice;
import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import java.util.*;
import java.util.function.*;

/**
 * Carrier-local bindings. Registration declares capabilities, attaching a unit acquires them.
 *
 * @param <D> installed device runtime passed to the configured hooks and bindings
 */
public final class TrainDeviceReg<D extends InstalledDevice> {
    /**
     * Identifies where one installed device is being attached. The route is checked when the physical
     * carriage is requested.
     *
     * @param id device instance UUID
     * @param manager train manager used for this mount
     * @param location current route and block position of the device
     */
    public record Mount(UUID id, TrainDeviceManager manager, TrainDeviceLocation location) {
        /**
         * Resolves the physical carriage through the train manager, checking the supplied address rather
         * than trusting its index alone.
         *
         * @return the indexed carriage for this mount
         * @throws IllegalArgumentException if the carriage is unknown or the route is stale
         */
        public CarriageDeviceManager carriage() {
            return manager.carriage(location);
        }
    }

    private static final Map<DeviceReg<?>, TrainDeviceReg<?>> REGISTRY = new IdentityHashMap<>();

    /**
     * Looks up a train binding by the equipment descriptor's identity, not its resource ID.
     *
     * @param type equipment descriptor used as the lookup key
     * @return its registered train binding, or null
     */
    public static TrainDeviceReg<?> find(DeviceReg<?> type) {
        return REGISTRY.get(type);
    }

    /**
     * Installs this binding under its equipment descriptor. Registering that same descriptor a second
     * time is rejected.
     *
     * @return this registered binding
     * @throws IllegalArgumentException if a binding already exists for this equipment descriptor
     */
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
        private Mount mountedAt;

        private Instance(D runtime) {
            this.runtime = Objects.requireNonNull(runtime);
        }

        /**
         * Returns the same installed runtime across refreshes and changes of mount.
         *
         * @return the retained device instance
         */
        public D runtime() {
            return runtime;
        }

        /**
         * Closes ordinary bindings before connecting the same runtime again. Explicitly shared
         * bindings can transfer ownership on the same route. A route change closes every handle first.
         *
         * @param location route at which to mount the device
         * @return the new aggregate connection
         * @throws IllegalStateException if an old handle fails to close. If the replacement was
         *         already acquired, all its handles are released before the failure is reported.
         */
        public Connection mount(Mount location) {
            var old = current;
            if (old != null && (mountedAt == null || location == null || mountedAt.location() == null
                    || mountedAt.manager() != location.manager()
                    || !mountedAt.id().equals(location.id())
                    || !mountedAt.location().sameRouting(location.location()))) {
                current = null;
                mountedAt = null;
                old.close();
                old = null;
            }
            if (old != null) old.closeExclusive();
            var next = attach(location, runtime, old);
            if (old != null) {
                old.relinquishShared(next);
                current = null;
                mountedAt = null;
                try {
                    old.close();
                } catch (RuntimeException failure) {
                    // No caller owns next yet, including any handles just transferred to it.
                    try {
                        next.close();
                    } catch (RuntimeException cleanup) {
                        failure.addSuppressed(cleanup);
                    }
                    throw failure;
                }
            }
            mountedAt = location;
            current = next;
            return next;
        }

        /**
         * Calls the configured refresh hook for this runtime and address. Without a hook this is a no-op.
         *
         * @param location current mount to pass to the hook
         */
        public void refresh(Mount location) {
            refresh.accept(location, runtime);
        }

        /**
         * Calls the configured input hook with this runtime and the supplied tick.
         *
         * @param tick control tick passed to the input hook
         */
        public void inputs(long tick) {
            inputs.accept(runtime, tick);
        }

        /**
         * Calls the configured monitoring hook with this runtime and the supplied tick.
         *
         * @param tick control tick passed to the monitoring hook
         */
        public void monitors(long tick) {
            monitors.accept(runtime, tick);
        }
    }

    /**
     * Calls the equipment factory once with the supplied UUID and compound. The returned runtime is
     * retained but no mount is acquired yet.
     *
     * @param id installed device identity
     * @param data device data passed to the factory without copying
     * @return a new, not-yet-mounted runtime holder
     * @throws NullPointerException if the equipment factory returns null
     */
    public Instance create(UUID id, net.minecraft.nbt.CompoundTag data) {
        return new Instance(device.factory().apply(id, data));
    }

    private BiConsumer<Mount, D> refresh = (mount, device) -> {};
    private ObjLongConsumer<D> inputs = (device, tick) -> {};
    private ObjLongConsumer<D> monitors = (device, tick) -> {};

    /**
     * Replaces this binding's mount-refresh hook; the default does nothing.
     *
     * @param refresh hook receiving a mount and the retained runtime
     * @return this binding for further configuration
     */
    public TrainDeviceReg<D> refresh(BiConsumer<Mount, D> refresh) {
        this.refresh = Objects.requireNonNull(refresh);
        return this;
    }

    /**
     * Replaces the hook used to publish the installed device's inputs.
     *
     * @param inputs hook receiving the runtime and control tick
     * @return this binding for further configuration
     */
    public TrainDeviceReg<D> inputs(ObjLongConsumer<D> inputs) {
        this.inputs = Objects.requireNonNull(inputs);
        return this;
    }

    /**
     * Replaces the hook used for the installed device's monitoring phase.
     *
     * @param monitors hook receiving the runtime and control tick
     * @return this binding for further configuration
     */
    public TrainDeviceReg<D> monitors(ObjLongConsumer<D> monitors) {
        this.monitors = Objects.requireNonNull(monitors);
        return this;
    }

    private record Binding<D>(BiFunction<Mount, D, AutoCloseable> acquire, boolean shared) {}
    private final List<Binding<D>> bindings = new ArrayList<>();
    private final DeviceReg<D> device;

    private TrainDeviceReg(DeviceReg<D> device) {
        this.device = Objects.requireNonNull(device);
    }

    /**
     * Starts configuring carrier bindings for a device definition. This neither enters the binding in
     * the registry nor attaches an instance.
     *
     * @param <D> installed device type
     * @param device equipment descriptor whose factory creates instances
     * @return a new unregistered binding
     */
    public static <D extends InstalledDevice> TrainDeviceReg<D> bind(DeviceReg<D> device) {
        return new TrainDeviceReg<>(device);
    }

    /**
     * Returns the equipment definition from which the installed runtime is created.
     *
     * @return the original equipment descriptor
     */
    public DeviceReg<D> device() {
        return device;
    }

    /**
     * Appends one acquisition in attachment order. It must return a non-null handle that releases the
     * resources it acquires.
     *
     * @param binding function of the mount and installed runtime
     * @return this binding for further configuration
     */
    public TrainDeviceReg<D> connect(BiFunction<Mount, D, AutoCloseable> binding) {
        bindings.add(new Binding<>(Objects.requireNonNull(binding), false));
        return this;
    }

    /**
     * Registers an idempotent acquisition that can overlap its previous handle on the same route.
     * Returning that identical handle transfers ownership to the new connection. A failed acquisition
     * leaves the previous shared handle live. Use {@link #connect(BiFunction)} for runtime-wide detach
     * callbacks or any binding that must close before it can reconnect.
     *
     * @param binding acquisition returning a shared handle or an independently releasable new handle
     * @return this binding
     */
    public TrainDeviceReg<D> connectShared(BiFunction<Mount, D, AutoCloseable> binding) {
        bindings.add(new Binding<>(Objects.requireNonNull(binding), true));
        return this;
    }

    /**
     * Adds a binding that resolves a train-level system from the mount's train manager and registers
     * the device in that system at attachment time.
     *
     * @param <C> capability accepted by the destination system
     * @param <T> train-level registration system
     * @param system descriptor for the train's system
     * @param capability maps the installed runtime to the capability to register
     * @return this binding for further configuration
     */
    public <C, T extends TrainDeviceSystem & ITrainDeviceRegistration<C>> TrainDeviceReg<D> connect(
            TrainSystemReg<T> system, Function<D, C> capability) {
        return connect(
                (mount, instance) ->
                        system.get(mount.manager())
                                .register(
                                        mount.location(), mount.id(), capability.apply(instance)));
    }

    /**
     * Adds a binding that checks the mount's current physical carriage and registers the capability
     * with that carriage's system, not with a train-level instance.
     *
     * @param <C> capability accepted by the destination system
     * @param <T> carriage-level registration system
     * @param system descriptor for the physical carriage's system
     * @param capability maps the installed runtime to the capability to register
     * @return this binding for further configuration
     */
    public <C, T extends CarriageDeviceSystem & ITrainDeviceRegistration<C>>
            TrainDeviceReg<D> connect(CarriageSystemReg<T> system, Function<D, C> capability) {
        return connect(
                (mount, instance) ->
                        system.get(mount.carriage())
                                .register(
                                        mount.location(), mount.id(), capability.apply(instance)));
    }

    /**
     * Acquires the configured bindings in order. If an acquisition throws a runtime exception,
     * previously acquired handles are closed in reverse order and any cleanup failure is suppressed on
     * the original exception.
     *
     * @param mount physical mount and current train route
     * @param instance already created runtime passed to every binding
     * @return one connection owning all successfully acquired handles
     */
    public Connection attach(Mount mount, D instance) {
        return attach(mount, instance, null);
    }

    private Connection attach(Mount mount, D instance, Connection previous) {
        var active = new Connection();
        try {
            for (var binding : bindings)
                active.parts.add(new Connection.Part(
                        Objects.requireNonNull(binding.acquire().apply(mount, instance)), binding.shared()));
            return active;
        } catch (RuntimeException e) {
            if (previous != null) active.relinquishShared(previous);
            try {
                active.close();
            } catch (RuntimeException failure) {
                e.addSuppressed(failure);
            }
            throw e;
        }
    }

    /**
     * Owns the handles acquired for a mount. Closing the connection does not discard the installed
     * device runtime.
     */
    public static final class Connection implements AutoCloseable {
        private record Part(AutoCloseable handle, boolean shared) {}
        private final List<Part> parts = new ArrayList<>();

        // Idempotent registrars can return a handle that is still owned by the surviving binding.
        private void relinquishShared(Connection owner) {
            parts.removeIf(part -> part.shared && owner.parts.stream()
                    .anyMatch(p -> p.shared && p.handle == part.handle));
        }

        private void closeExclusive() {
            closeParts(false);
        }

        /**
         * Releases the acquired handles in reverse order. Exceptions from close operations are collected
         * while the remaining handles are attempted. Closing an already emptied connection has no effect.
         *
         * @throws IllegalStateException if one or more handles fail to close; the underlying exceptions
         * are suppressed
         */
        public void close() {
            closeParts(true);
        }

        private void closeParts(boolean includeShared) {
            IllegalStateException failure = null;
            for (int i = parts.size() - 1; i >= 0; i--) {
                if (!includeShared && parts.get(i).shared) continue;
                try {
                    parts.remove(i).handle.close();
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

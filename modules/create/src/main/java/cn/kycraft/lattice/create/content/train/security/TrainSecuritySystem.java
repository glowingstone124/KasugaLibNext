package cn.kycraft.lattice.create.content.train.security;

import cn.kycraft.lattice.create.content.train.device.*;

import com.mojang.logging.LogUtils;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import org.slf4j.Logger;

import java.util.*;

/**
 * One security bus per CDS. Train-level callers are routed by current address.
 * <p>Exposes per-carriage acquisition through a train view and a store-owned local service. A
 * physical carriage's acquisition bus is distinct from its general information bus and analogue
 * circuit lines.
 */
public final class TrainSecuritySystem extends TrainDeviceSystem
        implements ITrainDeviceRegistration<TrainSecuritySystem.Capability> {
    private static final Logger LOGGER = LogUtils.getLogger();


    /** Factory and registered type for the per-train carriage acquisition system. */
    public static final TrainDeviceSystemType<TrainSecuritySystem> TYPE =
            TrainDeviceSystemType.of(
                    ResourceLocation.fromNamespaceAndPath("lattice", "train_security"),
                    TrainSecuritySystem::new);

    /**
     * A point-in-time listing of one attached acquisition provider on a carriage. Selection
     * and bypass are independent: a selected provider can remain listed while its inputs are
     * suppressed.
     *
     * @param id stable device ID scoped to the carriage
     * @param label provider's registration label
     * @param selected whether the carriage currently selects this ID
     * @param bypassed whether this ID is bypassed on the carriage
     */
    public record ProviderStatus(UUID id, String label, boolean selected, boolean bypassed) {}

    /**
     * Selects a passive event endpoint or a candidate source of train acquisition data.
     *
     * @param label display label for this device
     * @param provider acquisition provider, or {@code null} for an event endpoint
     */
    public record Capability(String label, TrainSignalProvider provider) {
        /**
         * Creates a capability for a device that publishes or subscribes to carriage events.
         *
         * @param label display label for this endpoint
         * @return endpoint capability
         */
        public static Capability endpoint(String label) {
            return new Capability(label, null);
        }
    }

    private static final class Context {
        final UUID id;
        final CarriageEventBus bus;
        final Map<UUID, DeviceConnection> devices = new LinkedHashMap<>();
        final Set<UUID> bypassed = new HashSet<>();
        UUID selected;
        String group = "";
        int minimum = 1;
        TrainSecuritySystem owner;
        CarriageEventBus.Port control;
        long lastSample = Long.MIN_VALUE;
        long lastDecision = Long.MIN_VALUE;
        double sampledSpeed;
        long tick = Long.MIN_VALUE;

        Context(UUID id) {
            this.id = id;
            bus = new CarriageEventBus(id);
        }
    }

    private final CarriageDeviceManager cds;
    private Context local;
    // Only a standalone simulator has no physical carriage to hold its state.
    private final Map<UUID, Context> simulated;

    /**
     * Creates a view over the supplied train's physical carriages, or a detached simulator with
     * explicitly addressed contexts.
     *
     * @param manager train device manager, or null for detached use
     */
    public TrainSecuritySystem(TrainDeviceManager manager) {
        super(manager);
        cds = null;
        simulated = trainView() ? null : new LinkedHashMap<>();
    }

    private TrainSecuritySystem(CarriageDeviceManager cds, Context context) {
        super(null);
        this.cds = cds;
        simulated = null;
        local = context;
        cds.store().persist("Security", () -> writeContext(local));
        rerouted();
    }

    /**
     * Creates the local acquisition service, restores the physical carriage's Security entry, and
     * installs its save callback. The carriage manager provides the installed service through its
     * security accessor.
     *
     * @param cds owner of the physical store
     * @return new local acquisition service
     */
    public static TrainSecuritySystem local(CarriageDeviceManager cds) {
        return new TrainSecuritySystem(cds, readContext(cds.id(), cds.store().saved("Security")));
    }

    private boolean trainView() {
        return manager != null && manager.getTrain() != null;
    }

    private List<Context> contexts() {
        if (cds != null) return List.of(local);
        if (trainView()) return manager.carriages().stream().map(c -> c.security().local).toList();
        return List.copyOf(simulated.values());
    }

    /** Signed metres per simulation tick for the local decision, or NaN without a current sample. */
    public double sampledSpeed() {
        return local != null && local.lastSample != Long.MIN_VALUE && local.lastSample == local.tick
                ? local.sampledSpeed
                : Double.NaN;
    }

    /**
     * Returns the acquisition event bus belonging to this physical carriage; a train view has no
     * single local bus.
     *
     * @return the physical context's acquisition bus
     * @throws NullPointerException if this is not a physical carriage service
     */
    public CarriageEventBus localEvents() {
        return Objects.requireNonNull(local, "A physical carriage is required").bus;
    }

    /** Retires the local carriage route, including live device ports and retained input validity. */
    public void invalidateRoute() {
        retire(local);
    }

    /**
     * Refreshes the physical carriage's control port and reroutes its remaining device ports to this
     * manager's current train and index.
     */
    public void rerouted() {
        context(cds.location(BlockPos.ZERO));
        for (var device : local.devices.values())
            device.port.relocate(cds.location(device.location().position()));
    }

    private Context context(TrainDeviceLocation location) {
        if (trainView()) return manager.carriage(location).security().context(location);
        if (cds != null) cds.check(location);
        Context c =
                cds != null
                        ? local
                        : simulated.computeIfAbsent(location.carriageId(), Context::new);
        c.owner = this;
        if (c.control == null || !c.control.active())
            c.control =
                    c.bus.attach(
                            location,
                            UUID.nameUUIDFromBytes(
                                    (c.id + "/tss")
                                            .getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                            "TSS");
        else c.control.relocate(location);
        return c;
    }

    /**
     * Registers an endpoint or acquisition source for one carriage. An active matching
     * registration can be reused and its routing metadata refreshed.
     * <p>The train view first resolves the physical carriage from the supplied route. Registration
     * reuses the matching live endpoint or provider, otherwise it closes the old attachment.
     *
     * @param location current route and device position
     * @param id device identity on the carriage
     * @param capability endpoint or provider capability
     * @return the connection that owns the registration
     */
    @Override
    public DeviceConnection register(TrainDeviceLocation location, UUID id, Capability capability) {
        return registerInternal(location, id, capability);
    }

    private DeviceConnection registerInternal(
            TrainDeviceLocation location, UUID id, Capability capability) {
        if (trainView())
            return manager.carriage(location).security().registerInternal(location, id, capability);
        Context c = context(location);
        var old = c.devices.get(id);
        if (old != null
                && old.active()
                && old.location().equals(location)
                && old.location().trainId().equals(location.trainId())
                && (old.capability.equals(capability)
                        || (old.capability.provider() == null && capability.provider() == null))) {
            old.port.relocate(location);
            return old;
        }
        // Query the extension before retiring a valid port or attaching a replacement.
        String group = capability.provider() == null ? ""
                : Objects.requireNonNull(capability.provider().redundancyGroup());
        if (old != null) old.close();
        var result = new DeviceConnection(c, capability, group,
                c.bus.attach(location, id, capability.label()));
        c.devices.put(id, result);
        return result;
    }

    /** Owns a device registration and its carriage event bus port. */
    public final class DeviceConnection implements ITrainDeviceRegistration.Connection {
        private final Context context;
        private final Capability capability;
        private final CarriageEventBus.Port port;
        private final AcquisitionFrame frame = new AcquisitionFrame();
        private final String group;
        private boolean resetFailed;

        private DeviceConnection(Context c, Capability capability, String group, CarriageEventBus.Port port) {
            this.context = c;
            this.capability = capability;
            this.port = port;
            this.group = group;
            if (deviceId().equals(c.selected)) c.group = group;
        }

        /**
         * Returns the connection's latest carriage-local device position and routing metadata.
         *
         * @return current port location
         */
        public TrainDeviceLocation location() {
            return port.location();
        }

        /**
         * Identifies the publisher or subscriber within its carriage.
         *
         * @return the connection's registered device ID
         */
        public UUID deviceId() {
            return port.deviceId();
        }

        /** False after detachment, replacement or transfer of this carriage context. */
        public boolean active() {
            return port.active() && context.owner == TrainSecuritySystem.this;
        }

        /** Update the route on the same carriage. A stale connection or carriage change is rejected. */
        public void relocate(TrainDeviceLocation next) {
            if (!active()) throw new IllegalStateException("Stale device connection");
            if (TrainSecuritySystem.this.context(next) != context)
                throw new IllegalArgumentException("Wrong carriage");
            port.relocate(next);
        }

        /**
         * Subscribes this port to one carriage event and optionally one emitter. Callbacks run
         * during the bus dispatch on the server thread. Closing the returned handle removes this
         * listener; closing the connection removes its subscriptions as well.
         *
         * @param type event descriptor
         * @param source required emitter ID, or null for all sources on the carriage
         * @param listener callback for matching live or retained messages
         * @param <T> payload type
         * @return a handle to remove this subscription
         * @throws IllegalStateException if the port has closed
         */
        public <T> AutoCloseable subscribe(
                CarriageEventBus.Type<T> type,
                UUID source,
                java.util.function.Consumer<CarriageEventBus.Message<T>> listener) {
            return port.subscribe(type, source, listener);
        }

        /**
         * Receives matching messages from any emitter on this carriage. For retained types,
         * previously delivered values are queued for replay; callbacks run during dispatch.
         *
         * @param type event descriptor
         * @param listener server-thread callback
         * @param <T> payload type
         * @return a closeable subscription owned by this port
         * @throws IllegalStateException if the port has closed
         */
        public <T> AutoCloseable subscribe(
                CarriageEventBus.Type<T> type,
                java.util.function.Consumer<CarriageEventBus.Message<T>> listener) {
            return port.subscribe(type, listener);
        }

        /**
         * Queues an event on this carriage. Speed, vehicle model and insulated-joint data are
         * accepted from the selected acquisition provider while it is active and enabled.
         * <p>Track codes are acquisition events too. Valid speed is converted from metres per second to
         * blocks per tick for the local circuit; other event types are forwarded without that conversion.
         *
         * @param <T> payload type
         * @param type event descriptor
         * @param value payload matching the descriptor
         * @param tick tick on which this reading occurred
         * @throws IllegalStateException if the connection is stale
         */
        public <T> void emit(CarriageEventBus.Type<T> type, T value, long tick) {
            if (!active()) throw new IllegalStateException("Stale device connection");
            boolean acquisition =
                    type.equals(TrainInputEvents.SPEED)
                            || type.equals(TrainInputEvents.TRACK_CODES)
                            || type.equals(TrainInputEvents.MODEL)
                            || type.equals(TrainInputEvents.JOINT)
                            || type.equals(TrainInputEvents.JOINT_LEVEL);
            if (acquisition) {
                // Providers may publish a model just once, even before group selection.
                // Cache it on its own frame without admitting any ineligible speed or pulses.
                if (type.equals(TrainInputEvents.MODEL) && !group.isEmpty()) {
                    frame.accept(value, tick);
                    return;
                }
                if (!eligible()) return;
                // A manually selected, non-redundant model is retained even without a speed pulse.
                if (group.isEmpty() && type.equals(TrainInputEvents.MODEL)) port.emit(type, value, tick);
                else frame.accept(value, tick);
                return;
            }
            port.emit(type, value, tick);
        }

        private boolean eligible() {
            return capability.provider() != null && active() && context.selected != null
                    && !context.bypassed.contains(deviceId())
                    && (deviceId().equals(context.selected)
                            || !group.isEmpty() && group.equals(context.group));
        }

        private void resetInput() {
            frame.resetSamples();
            if (capability.provider() == null) return;
            try {
                capability.provider().resetTransientInput();
                resetFailed = false;
            } catch (RuntimeException failure) {
                // A faulty extension must not suppress invalidity or block other devices.
                if (!resetFailed)
                    LOGGER.warn("Failed to reset input {} on carriage {}", deviceId(), context.id, failure);
                resetFailed = true;
            }
        }

        private void detach() {
            if (deviceId().equals(context.selected)) context.lastSample = Long.MIN_VALUE;
            port.close();
            context.devices.remove(deviceId(), this);
            resetInput();
        }

        /** Detaches this port and revokes a selected source even if its reset callback fails. */
        public void close() {
            if (!active()) return;
            boolean selected = deviceId().equals(context.selected);
            detach();
            if (selected) invalidate(context, "采集设备离线");
        }
    }

    private void invalidate(Context c, String reason) {
        invalidate(c, c.selected, reason);
    }

    private void invalidate(Context c, UUID reportedSelection, String reason) {
        publishInvalidity(c, reportedSelection, reason, true);
    }

    private void publishInvalidity(Context c, UUID reportedSelection, String reason, boolean disconnect) {
        c.lastSample = Long.MIN_VALUE;
        c.control.invalidate();
        var old = c.devices.get(c.selected);
        if (old != null) {
            if (disconnect) {
                old.port.invalidate();
            } else {
                // Missing votes and automatic failover leave independent channels connected.
                old.port.discardQueued(TrainInputEvents.SPEED);
                old.port.discardQueued(TrainInputEvents.TRACK_CODES);
                old.port.discardQueued(TrainInputEvents.JOINT);
                old.port.discardQueued(TrainInputEvents.JOINT_LEVEL);
                if (!old.group.isEmpty()) old.port.discardQueued(TrainInputEvents.MODEL);
            }
            old.resetInput();
        }
        c.control.emit(
                TrainInputEvents.VALIDITY,
                new TrainInputEvents.SourceValidity(reportedSelection, false, reason),
                c.tick);
    }

    /**
     * Lists the currently attached acquisition providers on this carriage, in registration
     * order. Passive endpoints are omitted. The list and its status values are snapshots.
     *
     * @param l current route for the carriage to inspect
     * @return an unmodifiable list of provider status values
     */
    public List<ProviderStatus> providers(TrainDeviceLocation l) {
        Context c = context(l);
        return c.devices.values().stream()
                .filter(d -> d.capability.provider() != null)
                .map(
                        d ->
                                new ProviderStatus(
                                        d.deviceId(),
                                        d.capability.label(),
                                        d.deviceId().equals(c.selected),
                                        c.bypassed.contains(d.deviceId())))
                .toList();
    }

    /**
     * Selects a registered provider and waits for a fresh speed sample on this carriage.
     *
     * @param l current carriage location
     * @param id provider registered at this carriage
     * @throws IllegalArgumentException if the device is absent or is not an input provider
     */
    public void selectProvider(TrainDeviceLocation l, UUID id) {
        Context c = context(l);
        var d = c.devices.get(id);
        if (d == null || d.capability.provider() == null)
            throw new IllegalArgumentException("Unknown provider");
        invalidate(c, "采集来源切换");
        c.selected = id;
        c.group = d.group;
        for (var source : c.devices.values()) source.frame.finish();
        invalidate(c, "等待新采样");
    }

    /**
     * Clears this carriage's source selection, discards the former source's transient
     * input and queues invalidity reporting a null selected source.
     *
     * @param l current route for the carriage
     */
    public void releaseProvider(TrainDeviceLocation l) {
        Context c = context(l);
        invalidate(c, null, "未选择采集来源");
        c.selected = null;
        c.group = "";
    }

    /**
     * Records a bypass flag for an attached device. For the selected acquisition source,
     * setting either value invalidates its current input; a non-bypassed source can then
     * supply a fresh speed sample.
     *
     * @param l current route for the carriage
     * @param id attached device whose flag is updated
     * @param value true to suppress acquisition from this device, false to remove the bypass
     * @throws IllegalArgumentException if no device with this ID is registered on the carriage
     */
    public void setBypassed(TrainDeviceLocation l, UUID id, boolean value) {
        Context c = context(l);
        if (!c.devices.containsKey(id)) throw new IllegalArgumentException("Unknown provider");
        c.devices.get(id).frame.finish();
        if (value) c.bypassed.add(id);
        else c.bypassed.remove(id);
        if (id.equals(c.selected)) invalidate(c, "采集来源旁路变更");
    }

    /** Minimum agreeing sensors for all monitors on the same carriage. */
    public int minimumSources(TrainDeviceLocation location) {
        return context(location).minimum;
    }

    /** Applies to the next sampling cycle. A missing vote never counts as a zero speed. */
    public void minimumSources(TrainDeviceLocation location, int minimum) {
        if (minimum < 1 || minimum > 999999) throw new IllegalArgumentException("最少相同路数应为正整数");
        context(location).minimum = minimum;
    }

    /** A selected sensor must prove speed itself, even when the consist reports zero. */
    public boolean requiresSample() {
        return local != null && local.selected != null;
    }

    /**
     * Decide once per simulation tick after acquisition. Only current-tick speeds with
     * the same frame and signed value agree. The current source breaks a tie only among
     * largest groups meeting the minimum. Failure invalidates speed for this tick.
     * All other channels come from the elected source on this carriage.
     */
    public void sample(long tick) {
        if (trainView()) {
            for (var car : manager.carriages()) car.security().sample(tick);
            return;
        }
        for (Context c : contexts()) {
            if (c.control == null || c.lastDecision == tick) continue;
            c.lastDecision = tick;
            c.tick = tick;
            var candidates = new LinkedHashMap<UUID, AcquisitionFrame>();
            for (var d : c.devices.values())
                if (d.eligible()) candidates.put(d.deviceId(), d.frame);
            UUID winner = AcquisitionFrame.elect(candidates, c.selected, c.minimum, tick);
            if (winner == null) {
                publishInvalidity(c, c.selected, c.selected == null ? "未选择采集来源" : "速度信号故障", false);
            } else {
                boolean switched = !winner.equals(c.selected);
                if (switched) {
                    publishInvalidity(c, c.selected, "采集来源切换", false);
                    c.selected = winner;
                }
                var source = c.devices.get(winner);
                c.sampledSpeed = source.frame.publish(source.port, tick, switched);
                c.lastSample = tick;
                c.control.emit(TrainInputEvents.VALIDITY,
                        new TrainInputEvents.SourceValidity(winner, true, ""), tick);
            }
            for (var d : c.devices.values()) d.frame.finish();
            c.bus.dispatch(tick);
        }
    }

    /**
     * Detaches all ports and discards retained validity on native body unload. Source selection
     * remains available when the carriage reconnects.
     *
     * @param location current native body route
     */
    public void disconnect(TrainDeviceLocation location) {
        if (trainView()) {
            var car = manager.findCarriage(location.carriageId());
            if (car != null && car.ownsRoute(location))
                car.security().disconnect(location);
            return;
        }
        if (cds != null && !cds.ownsRoute(location)) return;
        Context c = cds == null ? simulated.get(location.carriageId()) : local;
        if (c == null || c.owner != this || !c.id.equals(location.carriageId())) return;
        detachAll(c);
    }

    /**
     * Returns the running server overworld's game time when available. In a detached
     * environment it returns the location's last sampling tick, floored at zero.
     *
     * @param location carriage route used for the fallback
     * @return the tick to stamp on a device event
     */
    public long currentTick(TrainDeviceLocation location) {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return server != null && server.overworld() != null
                ? server.overworld().getGameTime()
                : Math.max(0, context(location).tick);
    }

    /**
     * Drains the bus once for a single carriage, without running the speed-freshness check
     * performed by {@link #sample(long)}.
     *
     * @param location current route for the target carriage
     * @param tick receipt tick for the dispatched messages
     * @throws IllegalStateException if its bus is already dispatching
     */
    public void dispatch(TrainDeviceLocation location, long tick) {
        context(location).bus.dispatch(tick);
    }

    private Context single() {
        var contexts = contexts();
        if (contexts.size() != 1)
            throw new IllegalStateException("Explicit carriage location required");
        return contexts.getFirst();
    }

    private TrainDeviceLocation singleLocation() {
        return single().control.location();
    }

    /**
     * Closes the matching device connection on the only known carriage, when present.
     * Closing a selected source reports invalidity but retains its selected ID.
     *
     * @param id device connection to remove
     * @throws IllegalStateException if the system has zero or multiple live carriage contexts
     */
    public void removeProvider(UUID id) {
        var d = single().devices.get(id);
        if (d != null) d.close();
    }

    /**
     * Selects the acquisition provider on the single known carriage.
     *
     * @param id registered provider to select
     * @throws IllegalStateException if the system has zero or multiple live carriage contexts
     * @throws IllegalArgumentException if the ID does not identify a registered provider
     */
    public void selectProvider(UUID id) {
        selectProvider(singleLocation(), id);
    }

    /**
     * Clears the acquisition selection on the single known carriage.
     *
     * @throws IllegalStateException if the system has zero or multiple live carriage contexts
     */
    public void releaseProvider() {
        releaseProvider(singleLocation());
    }

    /**
     * Updates a device's bypass flag on the single known carriage.
     *
     * @param id registered device to update
     * @param v true to enable bypass, false to remove it
     * @throws IllegalStateException if the system has zero or multiple live carriage contexts
     * @throws IllegalArgumentException if the device is not registered
     */
    public void setBypassed(UUID id, boolean v) {
        setBypassed(singleLocation(), id, v);
    }

    /**
     * Returns the provider snapshot for the single known carriage.
     *
     * @return the carriage's attached acquisition providers, in registration order
     * @throws IllegalStateException if the system has zero or multiple live carriage contexts
     */
    public List<ProviderStatus> providers() {
        return providers(singleLocation());
    }

    private void detachAll(Context c) {
        c.lastDecision = Long.MIN_VALUE;
        c.lastSample = Long.MIN_VALUE;
        for (var device : List.copyOf(c.devices.values())) device.detach();
        // The control port retains VALIDITY independently of the provider port.
        if (c.control != null) c.control.invalidate();
        c.bus.discardPending();
    }

    private void retire(Context c) {
        if (c.owner != null && c.owner != this) return;
        detachAll(c);
        if (c.control != null) c.control.close();
        c.control = null;
        c.owner = null;
    }

    private static CompoundTag writeContext(Context c) {
        CompoundTag t = new CompoundTag();
        t.putUUID("CarriageId", c.id);
        if (c.selected != null) t.putUUID("Selected", c.selected);
        t.putString("SourceGroup", c.group);
        t.putInt("MinimumSources", c.minimum);
        ListTag bypass = new ListTag();
        for (UUID id : c.bypassed) bypass.add(StringTag.valueOf(id.toString()));
        t.put("Bypassed", bypass);
        return t;
    }

    private static Context readContext(UUID id, CompoundTag t) {
        Context c = new Context(id);
        c.selected = t.hasUUID("Selected") ? t.getUUID("Selected") : null;
        c.group = t.getString("SourceGroup");
        c.minimum = Math.clamp(t.getInt("MinimumSources"), 1, 999999);
        for (Tag v : t.getList("Bypassed", Tag.TAG_STRING))
            c.bypassed.add(UUID.fromString(v.getAsString()));
        return c;
    }

    /**
     * Writes selection and bypass IDs for the currently available carriage contexts, not bus
     * subscriptions or queued samples. Attached trains normally persist each local service in its
     * physical store.
     *
     * @param tag target acquisition payload
     */
    @Override
    protected void writeData(CompoundTag tag) {
        ListTag list = new ListTag();
        for (var c : contexts()) list.add(writeContext(c));
        tag.put("Carriages", list);
    }

    /**
     * Rebuilds detached contexts from saved selection and bypass IDs, or replaces acquisition state
     * only on matching physical cars. A train view skips entries for absent cars.
     *
     * @param tag saved acquisition payload
     * @param version stored schema version
     */
    @Override
    protected void readData(CompoundTag tag, int version) {
        if (simulated != null) {
            for (var c : contexts()) retire(c);
            simulated.clear();
        }
        for (Tag entry : tag.getList("Carriages", Tag.TAG_COMPOUND)) {
            CompoundTag saved = (CompoundTag) entry;
            var id = saved.getUUID("CarriageId");
            if (simulated != null) {
                simulated.put(id, readContext(id, saved));
                continue;
            }
            var car = cds != null ? cds : manager.findCarriage(id);
            if (car == null || !id.equals(car.id())) continue;
            var security = car.security();
            security.invalidateRoute();
            security.local = readContext(id, saved);
            security.rerouted();
        }
    }
}

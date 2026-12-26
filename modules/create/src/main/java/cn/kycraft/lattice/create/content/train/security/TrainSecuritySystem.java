package cn.kycraft.lattice.create.content.train.security;

import cn.kycraft.lattice.create.content.train.device.*;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/**
 * One security bus per CDS. Train-level callers are routed by current address.
 * <p>Exposes per-carriage acquisition through a train view and a store-owned local service. A
 * physical carriage's acquisition bus is distinct from its general information bus and analogue
 * circuit lines.
 */
public final class TrainSecuritySystem extends TrainDeviceSystem
        implements ITrainDeviceRegistration<TrainSecuritySystem.Capability> {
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
        TrainSecuritySystem owner;
        CarriageEventBus.Port control;
        long lastSample = Long.MIN_VALUE;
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

    /**
     * Reads the selected provider's accepted speed only for the local context's current sample tick.
     * Speed events use metres per second; the returned value uses blocks per tick.
     *
     * @return signed current local speed in blocks per tick, or NaN when unavailable
     */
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

    /**
     * Retires the carriage's live acquisition ports and pending events and invalidates the sample tick
     * without discarding saved selection policy.
     */
    public void invalidateRoute() {
        retire(local);
        local.lastSample = Long.MIN_VALUE;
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
        if (old != null) old.close();
        var result =
                new DeviceConnection(c, capability, c.bus.attach(location, id, capability.label()));
        c.devices.put(id, result);
        return result;
    }

    /** Owns a device registration and its carriage event bus port. */
    public final class DeviceConnection implements ITrainDeviceRegistration.Connection {
        private final Context context;
        private final Capability capability;
        private final CarriageEventBus.Port port;

        private DeviceConnection(Context c, Capability capability, CarriageEventBus.Port port) {
            this.context = c;
            this.capability = capability;
            this.port = port;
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

        /**
         * Checks both the underlying port and ownership of its carriage context.
         *
         * @return whether the port is attached and the context belongs to this security system
         */
        public boolean active() {
            return port.active() && context.owner == TrainSecuritySystem.this;
        }

        /**
         * Updates routing metadata while keeping the same carriage context and subscriptions.
         *
         * @param next new position and route within this carriage context
         * @throws IllegalStateException if this connection is no longer active
         * @throws IllegalArgumentException if the location is stale on the attached train or
         *         selects a different carriage
         */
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
            if (acquisition
                    && (capability.provider() == null
                            || !deviceId().equals(context.selected)
                            || context.bypassed.contains(deviceId()))) return;
            if (type.equals(TrainInputEvents.SPEED)) {
                context.lastSample = tick;
                context.sampledSpeed = ((TrainInputEvents.Speed) value).metersPerSecond() / 20;
                context.control.emit(
                        TrainInputEvents.VALIDITY,
                        new TrainInputEvents.SourceValidity(context.selected, true, ""),
                        tick);
            }
            port.emit(type, value, tick);
        }

        private void detach() {
            port.close();
            context.devices.remove(deviceId(), this);
            if (capability.provider() != null) capability.provider().resetTransientInput();
        }

        /**
         * Detaches this device and its subscriptions. Closing the selected source reports loss
         * of acquisition while preserving its selected ID for reconnection. Closing an inactive
         * connection has no effect.
         */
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
        var old = c.devices.get(c.selected);
        if (old != null) {
            old.port.invalidate();
            if (old.capability.provider() != null) old.capability.provider().resetTransientInput();
        }
        c.lastSample = Long.MIN_VALUE;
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
     * Selects a registered acquisition provider on this carriage. Pending and retained input
     * from the outgoing provider is invalidated; the incoming source starts by awaiting a
     * fresh speed sample. Selecting an ID does not clear its bypass flag.
     *
     * @param l current route for the carriage
     * @param id registered acquisition device to select
     * @throws IllegalArgumentException if the ID does not identify a registered provider
     */
    public void selectProvider(TrainDeviceLocation l, UUID id) {
        Context c = context(l);
        var d = c.devices.get(id);
        if (d == null || d.capability.provider() == null)
            throw new IllegalArgumentException("Unknown provider");
        invalidate(c, "采集来源切换");
        c.selected = id;
        d.capability.provider().resetTransientInput();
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
        if (value) c.bypassed.add(id);
        else c.bypassed.remove(id);
        if (id.equals(c.selected)) invalidate(c, "采集来源旁路变更");
    }

    /**
     * Dispatches already published local inputs and invalidates the selected source if no valid speed
     * sample exists for this tick; an attached train delegates to its current physical cars. This does
     * not poll providers.
     *
     * @param tick current acquisition tick
     */
    public void sample(long tick) {
        if (trainView()) {
            for (var car : manager.carriages()) car.security().sample(tick);
            return;
        }
        for (Context c : contexts()) {
            if (c.control == null) continue;
            c.tick = tick;
            c.bus.dispatch(tick);
            if (c.lastSample != tick) {
                invalidate(c, "本tick无有效速度采样");
                c.bus.dispatch(tick);
            }
        }
    }

    /**
     * Retires live devices on the matching physical route without deleting its saved source selection;
     * an old train view does not disconnect a moved car.
     *
     * @param location carriage route to disconnect
     */
    public void disconnect(TrainDeviceLocation location) {
        if (trainView()) {
            var car = manager.findCarriage(location.carriageId());
            if (car != null && car.location(location.position()).sameRouting(location))
                car.security().disconnect(location);
            return;
        }
        Context c = cds == null ? simulated.get(location.carriageId()) : local;
        if (c == null || c.owner != this || !c.id.equals(location.carriageId())) return;
        for (var connection : List.copyOf(c.devices.values())) connection.detach();
        c.bus.discardPending();
        c.lastSample = Long.MIN_VALUE;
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

    private void retire(Context c) {
        if (c.owner != null && c.owner != this) return;
        for (var device : List.copyOf(c.devices.values())) device.detach();
        c.bus.discardPending();
        if (c.control != null) c.control.close();
        c.control = null;
        c.owner = null;
    }

    private static CompoundTag writeContext(Context c) {
        CompoundTag t = new CompoundTag();
        t.putUUID("CarriageId", c.id);
        if (c.selected != null) t.putUUID("Selected", c.selected);
        ListTag bypass = new ListTag();
        for (UUID id : c.bypassed) bypass.add(StringTag.valueOf(id.toString()));
        t.put("Bypassed", bypass);
        return t;
    }

    private static Context readContext(UUID id, CompoundTag t) {
        Context c = new Context(id);
        c.selected = t.hasUUID("Selected") ? t.getUUID("Selected") : null;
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

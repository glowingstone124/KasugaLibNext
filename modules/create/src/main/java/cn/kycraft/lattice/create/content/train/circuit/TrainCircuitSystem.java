package cn.kycraft.lattice.create.content.train.circuit;

import static cn.kycraft.lattice.create.content.train.circuit.CircuitLines.*;

import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;

import com.mojang.logging.LogUtils;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import org.slf4j.Logger;

import java.util.*;

/** Local circuit on a CDS, with a train view for shared actuators and old callers. */
public final class TrainCircuitSystem extends TrainDeviceSystem
        implements ITrainDeviceRegistration<TrainCircuitSystem.Capability> {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final TrainDeviceSystemType<TrainCircuitSystem> TYPE =
            TrainDeviceSystemType.of(
                    ResourceLocation.fromNamespaceAndPath("lattice", "train_circuit"),
                    TrainCircuitSystem::new);

    public enum TractionMode {
        LATTICE,
        NATIVE
    }

    public enum Role {
        CAB,
        MONITOR
    }

    public record CabInput(
            CabCommand.Reverser reverser,
            double traction,
            double brakeI,
            double brakeD,
            boolean emergency) {
        public CabInput {
            new CabCommand(reverser, traction, brakeI, brakeD);
        }

        public static CabInput idle() {
            return new CabInput(CabCommand.Reverser.NEUTRAL, 0, 0, 0, false);
        }
    }

    /**
     * Automatic trips may release at a proved standstill after this source withdraws them. Faults
     * and all ordinary three-argument requests still require explicit reset.
     */
    public record MonitorOutput(
            boolean tractionBlocked,
            double minimumBrake,
            boolean emergency,
            boolean releaseAtStop) {
        public MonitorOutput(boolean tractionBlocked, double minimumBrake, boolean emergency) {
            this(tractionBlocked, minimumBrake, emergency, false);
        }

        public MonitorOutput {
            if (releaseAtStop && !emergency) throw new IllegalArgumentException("not an emergency");
            if (!Double.isFinite(minimumBrake) || minimumBrake < 0 || minimumBrake > 1)
                throw new IllegalArgumentException("brake");
        }

        public static MonitorOutput clear() {
            return new MonitorOutput(false, 0, false);
        }
    }

    public record DeviceStatus(
            UUID id,
            String label,
            Role role,
            boolean bypassed,
            boolean selected,
            boolean connected) {}

    public record Resolution(
            boolean controlled,
            TractionMode mode,
            CabCommand command,
            boolean emergency,
            boolean tractionBlocked,
            List<UUID> activeMonitors) {}

    public record Capability(String label, Role role) {}

    public record CarriageOutput(UUID carriageId, Resolution resolution) {}

    public record CabPlacement(
            UUID id, TrainDeviceLocation location, net.minecraft.core.Direction facing) {}

    public record ArbitratedInput(boolean cabAuthority, Resolution resolution) {}

    public static Resolution uncontrolledResolution() {
        return new Resolution(
                false,
                TractionMode.NATIVE,
                new CabCommand(CabCommand.Reverser.NEUTRAL, 0d, 0d, 0d),
                false,
                false,
                List.of());
    }

    /**
     * Combines multiple carriage/body resolutions into one shared actuator/consist resolution:
     * suppresses traction when cab authority is ambiguous, while OR-ing {@code emergency} and
     * {@code tractionBlocked} and taking the maximum {@code brakeD} demand across all controlled
     * inputs.
     */
    public static Resolution combineResolutions(List<ArbitratedInput> inputs) {
        var controlled = inputs.stream().filter(i -> i.resolution().controlled()).toList();
        if (controlled.isEmpty()) return uncontrolledResolution();
        if (controlled.size() == 1) return controlled.getFirst().resolution();

        var authorities = controlled.stream().filter(ArbitratedInput::cabAuthority).toList();
        boolean authorityConflict = authorities.size() > 1;
        boolean emergency = false;
        boolean blocked = authorityConflict;
        double brakeD = 0d;
        double maxBrakeI = 0d;
        Set<UUID> activeMonitors = new LinkedHashSet<>();
        for (ArbitratedInput item : controlled) {
            Resolution r = item.resolution();
            emergency |= r.emergency();
            blocked |= r.tractionBlocked();
            brakeD = Math.max(brakeD, r.command().brakeD());
            maxBrakeI = Math.max(maxBrakeI, r.command().brakeI());
            activeMonitors.addAll(r.activeMonitors());
        }
        if (emergency) {
            brakeD = 1d;
            blocked = true;
        }

        TractionMode mode;
        CabCommand.Reverser reverser;
        double brakeI;
        double traction;
        if (authorities.size() == 1) {
            Resolution master = authorities.getFirst().resolution();
            mode = master.mode();
            reverser = master.command().reverser();
            brakeI = master.command().brakeI();
            if (brakeD > 0 || brakeI > 0) blocked = true;
            traction = blocked ? 0d : master.command().traction();
        } else {
            List<ArbitratedInput> modeSources = authorities.isEmpty() ? controlled : authorities;
            TractionMode firstMode = modeSources.getFirst().resolution().mode();
            boolean uniformMode =
                    modeSources.stream().allMatch(i -> i.resolution().mode() == firstMode);
            mode = uniformMode ? firstMode : TractionMode.NATIVE;
            reverser = CabCommand.Reverser.NEUTRAL;
            brakeI = authorities.isEmpty() ? 0d : maxBrakeI;
            if (brakeD > 0 || brakeI > 0) blocked = true;
            traction = 0d;
        }
        return new Resolution(
                true,
                mode,
                new CabCommand(reverser, traction, brakeI, brakeD),
                emergency,
                blocked,
                List.copyOf(activeMonitors));
    }

    /** Only the selected, connected cab in this carriage; placement is independent of handles. */
    public Optional<CabPlacement> selectedCab(TrainDeviceLocation location) {
        Context context = context(location);
        var device = context.devices.get(context.selected);
        if (device == null || !device.connected || context.bypassed.contains(device.id))
            return Optional.empty();
        return Optional.ofNullable(context.placements.get(device.id));
    }

    public List<CabPlacement> cabPlacements(TrainDeviceLocation location) {
        Context context = context(location);
        return context.devices.values().stream()
                .filter(d -> d.connected && d.role == Role.CAB)
                .map(d -> context.placements.get(d.id))
                .filter(Objects::nonNull)
                .filter(p -> p.location().carriageId().equals(location.carriageId()))
                .toList();
    }

    private final CarriageDeviceManager cds;
    // A detached test/compatibility circuit can model multiple locations without a Train.
    private final Map<UUID, Context> simulated;
    private final Context local = new Context();
    private Resolution execution = uncontrolledResolution();
    private boolean conflict;
    private Resolution requested = uncontrolledResolution();

    /** Numeric wires are always local. A train has no implicit shared circuit. */
    public CircuitLines lines() {
        return single().lines;
    }

    public Resolution demand() {
        return single().resolution;
    }

    public void refreshActuators() {
        if (!trainView()) return;
        var cars = manager.carriages();
        if (cars.isEmpty()) {
            execution = requested;
            return;
        }
        double weightSum = 0;
        double brakeSum = 0;
        double activeBrakeWeight = 0;
        boolean measured = false;
        for (var car : cars) {
            var local = car.circuit().local;
            var equip = car.equipment();
            double weight =
                    equip != null && Double.isFinite(equip.massKg()) && equip.massKg() > 0
                            ? equip.massKg()
                            : 1.0;
            double carBrake = local.resolution().command().brake();
            if (local.lines.driven(APPLIED_BRAKE)) {
                measured = true;
                carBrake = Math.clamp(local.lines.read(APPLIED_BRAKE), 0, 1);
            }
            weightSum += weight;
            brakeSum += carBrake * weight;
            if (carBrake >= 0.05) activeBrakeWeight += weight;
        }
        if (!measured) {
            execution = requested;
            return;
        }
        double force = brakeSum / weightSum;
        boolean blockTraction =
                requested.mode() == TractionMode.NATIVE
                        ? activeBrakeWeight > weightSum * 0.5 || force >= 0.05
                        : force > 0;
        execution = withBrake(requested, force, blockTraction);
    }

    private static Resolution withBrake(Resolution demand, double force, boolean blockTraction) {
        var cmd = demand.command();
        force = Math.clamp(force, 0, 1);
        boolean braking = force > 0;
        return new Resolution(
                demand.controlled() || braking,
                demand.mode(),
                new CabCommand(
                        cmd.reverser(),
                        blockTraction ? 0 : cmd.traction(),
                        blockTraction || braking ? 0 : cmd.brakeI(),
                        force),
                demand.emergency(),
                demand.tractionBlocked() || blockTraction,
                demand.activeMonitors());
    }

    public TrainCircuitSystem(TrainDeviceManager manager) {
        super(manager);
        cds = null;
        simulated = trainView() ? null : new LinkedHashMap<>();
    }

    private TrainCircuitSystem(CarriageDeviceManager cds, CompoundTag saved) {
        super(null);
        this.cds = cds;
        simulated = null;
        if (!saved.isEmpty()) local.readData(saved, 0);
        cds.store()
                .persist(
                        "Circuit",
                        () -> {
                            var tag = new CompoundTag();
                            local.writeData(tag);
                            return tag;
                        });
        rerouted();
    }

    public static TrainCircuitSystem local(CarriageDeviceManager cds) {
        return new TrainCircuitSystem(cds, cds.store().saved("Circuit"));
    }

    private boolean trainView() {
        return manager != null && manager.getTrain() != null;
    }

    private List<Context> contexts() {
        if (cds != null) return List.of(local);
        if (trainView()) return manager.carriages().stream().map(c -> c.circuit().local).toList();
        return List.copyOf(simulated.values());
    }

    public void invalidateRoute() {
        local.retireLiveOwnership();
        local.owner = null;
        local.localBrake = 0;
        local.resolution = execution = uncontrolledResolution();
    }

    public void rerouted() {
        local.owner = this;
        refreshRouting(local, cds.location(BlockPos.ZERO));
    }

    private Context context(TrainDeviceLocation location) {
        if (trainView()) return manager.carriage(location).circuit().context(location);
        if (cds != null) cds.check(location);
        Context result =
                cds != null
                        ? local
                        : simulated.computeIfAbsent(location.carriageId(), id -> new Context());
        if (cds == null || result.location == null) result.relocate(location);
        return result;
    }

    private void refreshRouting(Context c, TrainDeviceLocation location) {
        c.relocate(location);
    }

    private Context single() {
        if (cds != null) return local;
        var contexts = contexts();
        if (contexts.isEmpty() && !trainView()) return local;
        if (contexts.size() != 1)
            throw new IllegalStateException("Explicit carriage location required");
        return contexts.getFirst();
    }

    @Override
    public ITrainDeviceRegistration.Connection register(
            TrainDeviceLocation location, UUID id, Capability capability) {
        return capability.role() == Role.CAB
                ? registerCab(location, id, capability.label())
                : registerMonitor(location, id, capability.label());
    }

    /**
     * Connects a cab to the circuit for its carriage.
     *
     * @param location cab position and current route
     * @param id cab device identifier
     * @param label display label for status queries
     * @return a connection for submitting cab input and releasing the registration
     */
    public CabConnection registerCab(TrainDeviceLocation location, UUID id, String label) {
        if (trainView())
            return manager.carriage(location).circuit().registerCab(location, id, label);
        Context c = context(location);

        return new CabConnection(location, id, c, c.registerCab(id, label));
    }

    /**
     * Connects a protection monitor to the circuit for its carriage.
     *
     * @param location monitor position and current route
     * @param id monitor device identifier
     * @param label display label for status queries
     * @return a connection for publishing constraints and releasing the registration
     */
    public MonitorConnection registerMonitor(TrainDeviceLocation location, UUID id, String label) {
        if (trainView())
            return manager.carriage(location).circuit().registerMonitor(location, id, label);
        Context c = context(location);

        return new MonitorConnection(location, id, c, c.registerMonitor(id, label));
    }

    public CabConnection registerCab(UUID id, String label) {
        if (cds != null || trainView()) return registerCab(single().location, id, label);
        Context c = single();
        return new CabConnection(null, id, c, c.registerCab(id, label));
    }

    public MonitorConnection registerMonitor(UUID id, String label) {
        if (cds != null || trainView()) return registerMonitor(single().location, id, label);
        Context c = single();
        return new MonitorConnection(null, id, c, c.registerMonitor(id, label));
    }

    /** A cab attachment. Keep the connection open while the cab is available on its carriage. */
    public final class CabConnection implements ITrainDeviceRegistration.Connection {
        private final TrainDeviceLocation location;
        private final UUID id;
        private final Context context;
        private final long epoch;
        private final Context.CabConnection delegate;
        private boolean closed;

        private CabConnection(TrainDeviceLocation l, UUID id, Context c, Context.CabConnection d) {
            location = l;
            this.id = id;
            context = c;
            epoch = c.epoch;
            delegate = d;
            c.cabOwners.put(id, this);
        }

        private TrainDeviceLocation currentLocation() {
            if (location == null || context.location == null) return location;
            return new TrainDeviceLocation(
                    context.location.trainId(),
                    context.location.carriageIndex(),
                    location.carriageId(),
                    location.position());
        }

        public TrainDeviceLocation location() {
            return currentLocation();
        }

        public UUID deviceId() {
            return id;
        }

        public boolean active() {
            return !closed && context.cabOwners.get(id) == this && epoch == context.epoch;
        }

        /**
         * Records the cab's physical facing for the active connection. Call when cab placement is
         * established or changes so acquisition can determine its longitudinal orientation.
         *
         * @param facing cab's facing in the carriage frame
         */
        public void placement(net.minecraft.core.Direction facing) {
            TrainDeviceLocation current = currentLocation();
            if (!closed
                    && context.cabOwners.get(id) == this
                    && epoch == context.epoch
                    && current != null)
                context.placements.put(
                        id, new CabPlacement(id, current, Objects.requireNonNull(facing)));
        }

        /**
         * Publishes a cab request for circuit resolution. Submit through the current connection;
         * calls through expired, closed or replaced connections are ignored.
         *
         * @param input requested reverser, traction and braking settings
         */
        public void submit(CabInput input) {
            if (closed || context.cabOwners.get(id) != this || epoch != context.epoch) return;
            delegate.submit(Objects.requireNonNull(input));
        }

        @Override
        public void close() {
            if (!closed && epoch == context.epoch && context.cabOwners.remove(id, this)) {
                context.placements.remove(id);
                delegate.close();
            }
            closed = true;
        }
    }

    /** A protection monitor attachment that publishes constraints to its carriage circuit. */
    public final class MonitorConnection implements ITrainDeviceRegistration.Connection {
        private final TrainDeviceLocation location;
        private final UUID id;
        private final Context context;
        private final long epoch;
        private final Context.MonitorConnection delegate;
        private boolean closed;

        private MonitorConnection(
                TrainDeviceLocation l, UUID id, Context c, Context.MonitorConnection d) {
            location = l;
            this.id = id;
            context = c;
            epoch = c.epoch;
            delegate = d;
            c.monitorOwners.put(id, this);
        }

        private TrainDeviceLocation currentLocation() {
            if (location == null || context.location == null) return location;
            return new TrainDeviceLocation(
                    context.location.trainId(),
                    context.location.carriageIndex(),
                    location.carriageId(),
                    location.position());
        }

        public TrainDeviceLocation location() {
            return currentLocation();
        }

        public boolean active() {
            return !closed && context.monitorOwners.get(id) == this && epoch == context.epoch;
        }

        public UUID deviceId() {
            return id;
        }

        /**
         * Publishes the monitor's latest constraints for circuit resolution. Calls through expired,
         * closed or replaced connections are ignored.
         *
         * @param output constraints to contribute from this monitor
         */
        public void drive(MonitorOutput output) {
            if (closed || context.monitorOwners.get(id) != this || epoch != context.epoch) return;
            delegate.drive(Objects.requireNonNull(output));
        }

        @Override
        public void close() {
            if (!closed && epoch == context.epoch && context.monitorOwners.remove(id, this)) {
                delegate.close();
            }
            closed = true;
        }
    }

    public void selectCab(TrainDeviceLocation l, UUID id) {
        context(l).selectCab(id);
    }

    public void releaseCab(TrainDeviceLocation l) {
        context(l).releaseCab();
    }

    public void setBypassed(TrainDeviceLocation l, UUID id, boolean value) {
        context(l).setBypassed(id, value);
    }

    public void setTractionMode(TrainDeviceLocation l, TractionMode value) {
        context(l).setTractionMode(value);
    }

    public void selectProfile(TrainDeviceLocation l, ResourceLocation id) {
        context(l).selectProfile(id);
    }

    public ResourceLocation profileId(TrainDeviceLocation l) {
        return context(l).profileId();
    }

    public TractionMode tractionMode(TrainDeviceLocation l) {
        return context(l).tractionMode();
    }

    public void resetEmergency(TrainDeviceLocation l) {
        context(l).resetEmergency();
    }

    public List<DeviceStatus> devices(TrainDeviceLocation l) {
        return context(l).devices();
    }

    public Resolution resolution(TrainDeviceLocation l) {
        return context(l).resolution();
    }

    public boolean hasCabAuthority(TrainDeviceLocation l) {
        return context(l).hasActiveSelectedCab();
    }

    /** A consist summary must never be re-applied to individual physical bodies. */
    public Resolution effectiveResolution(TrainDeviceLocation l) {
        return context(l).resolution();
    }

    public Resolution output(UUID id) {
        if (trainView()) {
            var car = manager.findCarriage(id);
            return car == null ? uncontrolledResolution() : car.circuit().resolution();
        }
        Context c = cds == null ? simulated.get(id) : cds.id().equals(id) ? local : null;
        return c == null ? uncontrolledResolution() : c.resolution();
    }

    public double carriageBrake(UUID carriageId) {
        return output(carriageId).command().brake();
    }

    public void selectCab(UUID id) {
        single().selectCab(id);
    }

    public void releaseCab() {
        single().releaseCab();
    }

    public void setBypassed(UUID id, boolean value) {
        single().setBypassed(id, value);
    }

    public void setTractionMode(TractionMode value) {
        single().setTractionMode(value);
    }

    public void selectProfile(ResourceLocation id) {
        single().selectProfile(id);
    }

    public ResourceLocation profileId() {
        return single().profileId();
    }

    public TractionMode tractionMode() {
        return single().tractionMode();
    }

    public void resetEmergency() {
        single().resetEmergency();
    }

    public List<DeviceStatus> devices() {
        return single().devices();
    }

    private boolean nativeSpeedRequired() {
        var manager = cds != null ? cds.trainManager() : this.manager;
        return manager != null
                && manager.getTrain() != null
                && (cn.kycraft.lattice.create.compat.drive.NativeTdsCarrier.owns(manager.getTrain())
                        || cn.kycraft.lattice.create.content.train.drive.CreateDriveAdapter
                                .isLoconauticsShadow(manager.getTrain()));
    }

    public void observeSpeed(double speed) {
        double actual = nativeSpeedRequired() ? Double.NaN : speed;
        if (cds == null && !trainView()) local.observeSpeed(actual);
        for (var c : contexts()) c.observeSpeed(actual);
    }

    public void observeSpeed(TrainDeviceLocation l, double speed) {
        context(l).observeSpeed(speed);
    }

    public List<CarriageOutput> outputs() {
        return contexts().stream()
                .map(c -> new CarriageOutput(c.location.carriageId(), c.resolution()))
                .toList();
    }

    public boolean sharedExecutionConflict() {
        return conflict;
    }

    public boolean tractionResetRequired() {
        if (cds != null) return local.tractionResetRequired;
        if (!trainView() && simulated.isEmpty()) return local.tractionResetRequired;
        return contexts().stream().anyMatch(c -> c.tractionResetRequired);
    }

    public Resolution resolution() {
        return cds == null ? execution : local.resolution();
    }

    private Resolution execute(Context master, boolean conflict) {
        this.conflict = conflict;
        CabInput remote = null;
        if (master != null && master != local) {
            var input = master.devices.get(master.selected).input;
            // A through cable does not add a motor to a trailer.
            boolean powered = local.acceptsControl(cds);
            // A pneumatic application travels over the pipes, never over a jumper.
            double brake = master.lines.driven(DISTRIBUTOR) ? 0 : input.brakeD();
            if (powered || brake > 0)
                remote =
                        new CabInput(
                                input.reverser(), powered ? input.traction() : 0, 0, brake, false);
        }
        var result = local.resolve(master != null && master.masterAtZero(), remote, conflict);
        return result;
    }

    /**
     * Gather all local requests before resolving any receiver. Only the shared actuator uses the
     * summary.
     */
    public Resolution resolve() {
        if (cds != null) {
            cds.trainManager().circuit().resolve();
            return local.resolution();
        }
        var contexts = contexts();
        if (contexts.isEmpty()) {
            conflict = false;
            Resolution empty =
                    trainView() ? uncontrolledResolution() : local.resolve(local.masterAtZero());
            requested = execution = empty;
            return empty;
        }

        var inputs = new ArrayList<ArbitratedInput>();
        conflict = false;
        if (trainView()) {
            // The order is physical. A broken jumper separates two independent control groups.
            int start = 0;
            for (int end = 1; end <= contexts.size(); end++) {
                if (end < contexts.size()
                        && manager.controlConnected(
                                contexts.get(end - 1).location.carriageId(),
                                contexts.get(end).location.carriageId())) continue;
                resolveGroup(contexts.subList(start, end), inputs);
                start = end;
            }
        } else {
            var masters = contexts.stream().filter(Context::hasActiveSelectedCab).toList();
            conflict = masters.size() > 1;
            for (var c : contexts) {
                var result = c.resolve(masters.size() == 1 && masters.getFirst().masterAtZero());
                if (result.controlled())
                    inputs.add(new ArbitratedInput(c.hasActiveSelectedCab(), result));
            }
        }
        requested = execution = combineResolutions(inputs);
        refreshActuators();
        return execution;
    }

    private void resolveGroup(List<Context> group, List<ArbitratedInput> outputs) {
        Context master = null;
        boolean collision = false;
        for (var car : group) {
            if (!car.hasActiveSelectedCab()) continue;
            if (master != null) {
                collision = true;
                master = null;
                break;
            }
            master = car;
        }
        conflict |= collision;
        for (var car : group) {
            var result = car.owner.execute(master, collision);
            if (result.controlled())
                outputs.add(new ArbitratedInput(car.hasActiveSelectedCab(), result));
        }
    }

    @Override
    protected void writeData(CompoundTag tag) {
        ListTag list = new ListTag();
        for (var c : contexts()) {
            CompoundTag t = new CompoundTag();
            t.putUUID("CarriageId", c.location.carriageId());
            c.writeData(t);
            list.add(t);
        }
        tag.put("Carriages", list);
        if (list.isEmpty() && simulated != null) local.writeData(tag);
    }

    @Override
    protected void readData(CompoundTag tag, int version) {
        for (var c : contexts()) c.retireLiveOwnership();
        if (simulated != null) simulated.clear();
        for (Tag entry : tag.getList("Carriages", Tag.TAG_COMPOUND)) {
            CompoundTag saved = (CompoundTag) entry;
            var id = saved.getUUID("CarriageId");
            if (simulated != null) {
                var context = new Context();
                context.relocate(new TrainDeviceLocation(new UUID(0, 0), 0, id, BlockPos.ZERO));
                context.readData(saved, version);
                simulated.put(id, context);
            } else {
                var car = cds != null ? cds : manager.findCarriage(id);
                if (car != null && car.id().equals(id))
                    car.circuit().local.readData(saved, version);
            }
        }
        execution = uncontrolledResolution();
        if (simulated != null) {
            if (simulated.isEmpty()) local.readData(tag, version);
            resolve();
        }
    }

    private static final class Context {
        TrainCircuitSystem owner;
        long epoch;
        TrainDeviceLocation location;

        private static final class Device {
            final UUID id;
            final String label;
            final Role role;
            CabInput input = CabInput.idle();
            boolean hasCabInput;
            MonitorOutput output = MonitorOutput.clear();
            boolean latched;
            boolean automatic;
            boolean connected = true;

            void acceptCabInput(CabInput value) {
                input = Objects.requireNonNull(value);
                hasCabInput = true;
            }

            Device(UUID id, String label, Role role) {
                this.id = id;
                this.label = label;
                this.role = role;
            }
        }

        private final Map<UUID, Device> devices = new LinkedHashMap<>();
        private final Map<UUID, TrainCircuitSystem.CabConnection> cabOwners = new HashMap<>();
        private final Map<UUID, TrainCircuitSystem.MonitorConnection> monitorOwners =
                new HashMap<>();
        private final Map<UUID, CabPlacement> placements = new HashMap<>();
        private final Set<UUID> bypassed = new HashSet<>();
        private boolean engaged;
        private ResourceLocation profileId = TrainCircuitProfiles.BASIC;
        private boolean profileEmergency;
        private boolean tractionResetRequired;
        private MonitorOutput profileOutput = MonitorOutput.clear();
        private UUID selected;
        private TractionMode mode = TractionMode.LATTICE;
        private Resolution resolution =
                new Resolution(
                        false,
                        mode,
                        new CabCommand(CabCommand.Reverser.NEUTRAL, 0d, 0d, 0d),
                        false,
                        false,
                        List.of());

        boolean hasActiveSelectedCab() {
            Device cab = devices.get(selected);
            return cab != null
                    && cab.role == Role.CAB
                    && cab.connected
                    && !bypassed.contains(cab.id);
        }

        boolean masterAtZero() {
            // An idle default on registration or reload is not a handle observation.
            // Neither a neutral reverser nor a suppressed output proves zero traction demand.
            Device cab = devices.get(selected);
            return hasActiveSelectedCab() && cab.hasCabInput && cab.input.traction() == 0;
        }

        void relocate(TrainDeviceLocation next) {
            net.minecraft.core.BlockPos pos =
                    location != null && net.minecraft.core.BlockPos.ZERO.equals(next.position())
                            ? location.position()
                            : next.position();
            location =
                    new TrainDeviceLocation(
                            next.trainId(), next.carriageIndex(), next.carriageId(), pos);
            if (!placements.isEmpty()) {
                for (var entry : List.copyOf(placements.entrySet())) {
                    CabPlacement p = entry.getValue();
                    TrainDeviceLocation updated =
                            new TrainDeviceLocation(
                                    next.trainId(),
                                    next.carriageIndex(),
                                    next.carriageId(),
                                    p.location().position());
                    if (!p.location().sameRouting(updated)) {
                        placements.put(
                                entry.getKey(), new CabPlacement(p.id(), updated, p.facing()));
                    }
                }
            }
        }

        void retireLiveOwnership() {
            epoch++;
            cabOwners.clear();
            monitorOwners.clear();
            placements.clear();
            for (Device d : devices.values()) {
                if (d.role == Role.CAB) {
                    d.latched |= d.input.emergency();
                    d.input = CabInput.idle();
                    d.hasCabInput = false;
                    d.connected = false;
                } else if (d.role == Role.MONITOR) {
                    d.latched |= d.output.emergency();
                    d.connected = false;
                }
            }
        }

        private Device register(UUID id, String label, Role role) {
            Objects.requireNonNull(id);
            Objects.requireNonNull(label);
            Device old = devices.get(id);
            if (old != null && old.role != role)
                throw new IllegalArgumentException("Device role changed");
            if (old != null && old.connected) return old;
            Device d = new Device(id, label, role);
            d.latched = old != null && old.latched;
            if (old != null) {
                d.output = old.output;
                d.automatic = old.automatic;
            }
            devices.put(id, d);
            return d;
        }

        public CabConnection registerCab(UUID id, String label) {
            return new CabConnection(register(id, label, Role.CAB));
        }

        public MonitorConnection registerMonitor(UUID id, String label) {
            return new MonitorConnection(register(id, label, Role.MONITOR));
        }

        public final class CabConnection implements AutoCloseable {
            private final Device device;

            private CabConnection(Device d) {
                device = d;
            }

            public void submit(CabInput input) {
                if (device.connected && devices.get(device.id) == device)
                    device.acceptCabInput(input);
            }

            @Override
            public void close() {
                remove(device);
            }
        }

        public final class MonitorConnection implements AutoCloseable {
            private final Device device;

            private MonitorConnection(Device d) {
                device = d;
            }

            public void drive(MonitorOutput output) {
                if (device.connected && devices.get(device.id) == device)
                    device.output = Objects.requireNonNull(output);
            }

            @Override
            public void close() {
                remove(device);
            }
        }

        private void remove(Device d) {
            if (devices.get(d.id) != d || !d.connected) return;
            d.connected = false;
            if (d.role == Role.MONITOR
                    && (d.latched
                            || d.output.emergency()
                            || d.output.minimumBrake() > 0
                            || d.output.tractionBlocked())) {
                // Losing an active protection source is a fault, not permission to release the
                // brakes.
                d.latched = true;
                d.automatic = false;
                d.output = new MonitorOutput(true, d.output.minimumBrake(), true);
            } else if (d.role == Role.CAB && (d.latched || d.input.emergency())) {
                d.latched = true;
                d.input = CabInput.idle();
            } else devices.remove(d.id, d);
            if (Objects.equals(selected, d.id)) selected = null;
        }

        public void selectCab(UUID id) {
            Device d = devices.get(id);
            if (d == null || d.role != Role.CAB || !d.connected)
                throw new IllegalArgumentException("Unknown cab");
            selected = id;
            engaged = true;
        }

        public void releaseCab() {
            selected = null;
        }

        public void setBypassed(UUID id, boolean value) {
            if (!devices.containsKey(id)) throw new IllegalArgumentException("Unknown device");
            if (value) bypassed.add(id);
            else bypassed.remove(id);
        }

        public void setTractionMode(TractionMode value) {
            mode = Objects.requireNonNull(value);
            engaged = true;
        }

        public void selectProfile(ResourceLocation id) {
            TrainCircuitProfiles.get(id);
            profileId = id;
        }

        public ResourceLocation profileId() {
            return profileId;
        }

        public TractionMode tractionMode() {
            return mode;
        }

        /** A source must withdraw its emergency level before its latch can be reset. */
        private double speed = Double.NaN;

        /** Existing explicit speed observation, in blocks/tick. No sensor access. */
        public void observeSpeed(double speed) {
            this.speed = speed;
        }

        private double provedSpeed() {
            double measurement = lines.read(SPEED);
            return Double.isFinite(measurement) ? measurement : speed;
        }

        public void resetEmergency() {
            double speed = provedSpeed();
            if (!Double.isFinite(speed) || Math.abs(speed) > 1e-6) return;
            Device cab = devices.get(selected);
            if (cab != null && cab.input.traction() != 0) return;
            for (Device d : devices.values()) {
                if (!d.connected) {
                    d.latched = false;
                    d.automatic = false;
                    d.output = MonitorOutput.clear();
                    d.input = CabInput.idle();
                } else if (!(d.role == Role.CAB ? d.input.emergency() : d.output.emergency())) {
                    d.latched = false;
                    d.automatic = false;
                }
            }
            if (!profileOutput.emergency()) profileEmergency = false;
        }

        public List<DeviceStatus> devices() {
            return devices.values().stream()
                    .map(
                            d ->
                                    new DeviceStatus(
                                            d.id,
                                            d.label,
                                            d.role,
                                            bypassed.contains(d.id),
                                            Objects.equals(selected, d.id),
                                            d.connected))
                    .toList();
        }

        private final CircuitLines lines = new CircuitLines();
        private double localBrake;

        Context() {
            lines.provide(MASTER, () -> hasActiveSelectedCab() ? 1 : 0);
            lines.provide(TRACTION, () -> resolution.command().traction());
            lines.provide(
                    REVERSER,
                    () ->
                            switch (resolution.command().reverser()) {
                                case FORWARD -> 1;
                                case REVERSE -> -1;
                                default -> 0;
                            });
            lines.provide(TRAIN_BRAKE, () -> localBrake);
            lines.provide(INDEPENDENT_BRAKE, () -> resolution.command().brakeI());
            lines.provide(EMERGENCY, () -> resolution.emergency() ? 1 : 0);
        }

        public Resolution resolution() {
            if (!lines.driven(APPLIED_BRAKE)) return resolution;
            double force = Math.clamp(lines.read(APPLIED_BRAKE), 0, 1);
            return withBrake(resolution, force, force > 0);
        }

        /** Called once after all input/monitor phases. No world or vehicle reads occur here. */
        boolean acceptsControl(CarriageDeviceManager car) {
            if (devices.values().stream().anyMatch(d -> d.connected && d.role == Role.CAB))
                return true;
            var equipment = car.equipment();
            return equipment != null
                    && equipment.axles().stream().anyMatch(a -> a.tractionNewtons() > 0);
        }

        Resolution resolve(boolean masterAtZero) {
            return resolve(masterAtZero, null, false);
        }

        Resolution resolve(boolean masterAtZero, CabInput remote, boolean conflict) {
            double speed = provedSpeed();
            Device cab = devices.get(selected);
            boolean selectedCab = cab != null && cab.connected && !bypassed.contains(cab.id);
            CabInput input = remote != null ? remote : selectedCab ? cab.input : CabInput.idle();
            double brake = input.brakeD();
            // A trailing valve may exhaust for its own protection, never for a copied handle.
            localBrake = selectedCab ? cab.input.brakeD() : 0;
            boolean emergency = false, blocked = conflict;
            List<UUID> active = new ArrayList<>();
            List<MonitorOutput> monitorInputs = new ArrayList<>();
            for (Device d : devices.values()) {
                boolean level = d.role == Role.CAB ? d.input.emergency() : d.output.emergency();
                if (level) {
                    // An automatic trip must never downgrade an existing manual or fault latch.
                    d.automatic =
                            (!d.latched || d.automatic)
                                    && d.role == Role.MONITOR
                                    && d.output.releaseAtStop();
                    d.latched = true;
                } else if (d.automatic
                        && d.connected
                        && Double.isFinite(speed)
                        && Math.abs(speed) <= 1e-6) {
                    // The brake releases at standstill even under power. Only an effective
                    // automatic trip can require the driver to return the handle to zero.
                    if (!bypassed.contains(d.id)) tractionResetRequired = true;
                    d.latched = false;
                    d.automatic = false;
                }
                if (bypassed.contains(d.id)) continue;
                if (d.role == Role.CAB) {
                    emergency |= d.latched;
                    continue;
                }
                monitorInputs.add(d.output);
                emergency |= d.latched;
                blocked |= d.output.tractionBlocked();
                localBrake = Math.max(localBrake, d.output.minimumBrake());
                brake = Math.max(brake, d.output.minimumBrake());
                if (d.latched || d.output.tractionBlocked() || d.output.minimumBrake() > 0)
                    active.add(d.id);
            }
            profileOutput =
                    Objects.requireNonNull(
                            TrainCircuitProfiles.get(profileId)
                                    .additionalConstraints(input, List.copyOf(monitorInputs)));
            profileEmergency |= profileOutput.emergency();
            emergency |= profileEmergency;
            blocked |= profileOutput.tractionBlocked();
            localBrake = Math.max(localBrake, profileOutput.minimumBrake());
            brake = Math.max(brake, profileOutput.minimumBrake());
            if (emergency) {
                brake = 1;
                blocked = true;
            }
            if (!emergency && masterAtZero) tractionResetRequired = false;
            blocked |= tractionResetRequired || brake > 0 || input.brakeI() > 0;
            engaged |= selectedCab || !active.isEmpty() || emergency || blocked || brake > 0;
            boolean controlled = engaged || remote != null;
            resolution =
                    new Resolution(
                            controlled,
                            mode,
                            new CabCommand(
                                    input.reverser(),
                                    blocked ? 0 : input.traction(),
                                    input.brakeI(),
                                    brake),
                            emergency,
                            blocked,
                            List.copyOf(active));
            return resolution;
        }

        void writeData(CompoundTag tag) {
            tag.putString("TractionMode", mode.name());
            tag.putBoolean("Engaged", engaged);
            tag.putString("Profile", profileId.toString());
            tag.putBoolean("ProfileEmergency", profileEmergency);
            tag.putBoolean("TractionResetRequired", tractionResetRequired);
            if (selected != null) tag.putUUID("SelectedCab", selected);
            ListTag settings = new ListTag();
            Set<UUID> ids = new HashSet<>(bypassed);
            devices.values().forEach(d -> ids.add(d.id));
            for (UUID id : ids) {
                Device d = devices.get(id);
                CompoundTag t = new CompoundTag();
                t.putUUID("Id", id);
                t.putBoolean("Bypassed", bypassed.contains(id));
                t.putBoolean("Emergency", d != null && d.latched);
                if (d != null) {
                    t.putString("Label", d.label);
                    t.putString("Role", d.role.name());
                    t.putBoolean("TractionBlocked", d.output.tractionBlocked());
                    t.putDouble("MinimumBrake", d.output.minimumBrake());
                    t.putBoolean("RequestedEmergency", d.output.emergency());
                    t.putBoolean("AutomaticLatch", d.automatic);
                    t.putBoolean("ReleaseAtStop", d.output.releaseAtStop());
                }
                settings.add(t);
            }
            tag.put("Devices", settings);
        }

        void readData(CompoundTag tag, int version) {
            cabOwners.clear();
            monitorOwners.clear();
            placements.clear();
            devices.clear();
            bypassed.clear();
            mode = parseTractionMode(tag);
            engaged = tag.getBoolean("Engaged");
            profileId = parseProfileId(tag);
            profileEmergency = tag.getBoolean("ProfileEmergency");
            tractionResetRequired = tag.getBoolean("TractionResetRequired");
            profileOutput = MonitorOutput.clear();
            selected = tag.hasUUID("SelectedCab") ? tag.getUUID("SelectedCab") : null;
            for (Tag entry : tag.getList("Devices", Tag.TAG_COMPOUND)) {
                CompoundTag t = (CompoundTag) entry;
                if (!t.hasUUID("Id")) continue;
                UUID id = t.getUUID("Id");
                if (t.getBoolean("Bypassed")) bypassed.add(id);
                if (t.contains("Role", Tag.TAG_STRING)) {
                    Role role = parseRole(t.getString("Role"), id);
                    if (role == null) continue;
                    Device d = new Device(id, t.getString("Label"), role);
                    d.connected = false;
                    d.latched = t.getBoolean("Emergency");
                    d.automatic =
                            role == Role.MONITOR && d.latched && t.getBoolean("AutomaticLatch");
                    double minBrake = t.getDouble("MinimumBrake");
                    if (!Double.isFinite(minBrake)) minBrake = 0d;
                    minBrake = Math.clamp(minBrake, 0d, 1d);
                    d.output =
                            new MonitorOutput(
                                    t.getBoolean("TractionBlocked"),
                                    minBrake,
                                    t.getBoolean("RequestedEmergency"),
                                    role == Role.MONITOR
                                            && t.getBoolean("RequestedEmergency")
                                            && t.getBoolean("ReleaseAtStop"));
                    devices.put(id, d);
                }
            }
            resolve(false);
        }

        private static TractionMode parseTractionMode(CompoundTag tag) {
            if (!tag.contains("TractionMode", Tag.TAG_STRING)) return TractionMode.LATTICE;
            String raw = tag.getString("TractionMode");
            if ("KASUGA".equalsIgnoreCase(raw)) return TractionMode.LATTICE;
            try {
                return TractionMode.valueOf(raw);
            } catch (IllegalArgumentException e) {
                LOGGER.warn("未知牵引模式 '{}'，已降级为 LATTICE", raw);
                return TractionMode.LATTICE;
            }
        }

        private static ResourceLocation parseProfileId(CompoundTag tag) {
            if (!tag.contains("Profile", Tag.TAG_STRING)) return TrainCircuitProfiles.BASIC;
            String raw = tag.getString("Profile");
            ResourceLocation parsed = ResourceLocation.tryParse(raw);
            if (parsed != null && "kasuga".equals(parsed.getNamespace())) {
                parsed = ResourceLocation.fromNamespaceAndPath("lattice", parsed.getPath());
            }
            if (parsed != null && TrainCircuitProfiles.ids().contains(parsed)) {
                return parsed;
            }
            LOGGER.warn("未知或非法的列车电路配置 '{}'，已降级为 {}", raw, TrainCircuitProfiles.BASIC);
            return TrainCircuitProfiles.BASIC;
        }

        private static Role parseRole(String raw, UUID id) {
            try {
                return Role.valueOf(raw);
            } catch (IllegalArgumentException e) {
                LOGGER.warn("未知列车电路设备角色 '{}'（设备 {}），已跳过该设备状态恢复", raw, id);
                return null;
            }
        }
    }
}

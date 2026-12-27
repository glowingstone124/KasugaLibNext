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

/**
 * Local circuit on a CDS, with a train view for shared actuators and old callers.
 * <p>Obtain the train view through {@link TrainDeviceManager#circuit()} and a physical circuit
 * through {@link CarriageDeviceManager#circuit()}. The former gathers car requests by connected
 * group for shared actuators; a car keeps its own ports, lines and local output.
 */
public final class TrainCircuitSystem extends TrainDeviceSystem
        implements ITrainDeviceRegistration<TrainCircuitSystem.Capability> {
    private static final Logger LOGGER = LogUtils.getLogger();
    /**
     * Factory and registry key for the train's circuit system, {@code lattice:train_circuit}.
     */
    public static final TrainDeviceSystemType<TrainCircuitSystem> TYPE =
            TrainDeviceSystemType.of(
                    ResourceLocation.fromNamespaceAndPath("lattice", "train_circuit"),
                    TrainCircuitSystem::new);

    /**
     * Selects which drive path supplies traction while the circuit's braking and protection constraints remain active.
     */
    public enum TractionMode {
        /**
         * Use the circuit's resolved cab demand as the requested traction.
         */
        LATTICE,
        /**
         * Let the vehicle's native drive supply traction subject to the circuit's constraints.
         */
        NATIVE
    }

    /**
     * Selects which kind of signal a device contributes to its carriage circuit.
     */
    public enum Role {
        /**
         * Publishes driver input; the selected, connected and unbypassed cab supplies the driving command.
         */
        CAB,
        /**
         * Publishes protective restrictions that combine with the cab and other protection sources.
         */
        MONITOR
    }

    /** Local cab demand before authority arbitration. Emergency remains independent of traction authority. */
    public record CabInput(
            CabCommand.Reverser reverser,
            double traction,
            double brakeI,
            double brakeD,
            boolean emergency) {
        /**
         * Validates the direction and all three analog handle positions.
         *
         * @param reverser requested driving direction
         * @param traction traction handle position, from zero to one
         * @param brakeI independent (carriage-local) brake demand, from zero to one
         * @param brakeD distributed (trainline) brake demand, from zero to one
         * @param emergency whether the cab is asserting its emergency level
         * @throws NullPointerException if the reverser is null
         * @throws IllegalArgumentException if any analog demand is non-finite or outside the closed interval from zero to one
         */
        public CabInput {
            new CabCommand(reverser, traction, brakeI, brakeD);
        }

        /**
         * Creates a neutral cab request with all handles at zero.
         *
         * @return idle input with no emergency request
         */
        public static CabInput idle() {
            return new CabInput(CabCommand.Reverser.NEUTRAL, 0, 0, 0, false);
        }
    }

    /**
     * One monitor constrains traction, requests a brake floor in [0, 1] and may trip emergency.
     * A clear request withdraws this contribution without resetting other devices or latched trips.
     * Automatic trips may release at a proved standstill after this source withdraws them. Faults
     * and all ordinary three-argument requests still require explicit reset.
     * <p>A monitor can block traction, set a brake floor or assert an emergency. Only an emergency can
     * opt into release after the connected source withdraws it at proved standstill.
     *
     * @param tractionBlocked whether to block traction
     * @param minimumBrake finite distributed-brake floor from 0 to 1
     * @param emergency whether this source asserts emergency
     * @param releaseAtStop whether this emergency is eligible for automatic release at a proved stop
     */
    public record MonitorOutput(
            boolean tractionBlocked,
            double minimumBrake,
            boolean emergency,
            boolean releaseAtStop) {
        /**
         * Creates an ordinary monitor request. This overload never opts into automatic release at a stop.
         *
         * @param tractionBlocked whether to block traction
         * @param minimumBrake finite brake floor from 0 to 1
         * @param emergency whether to assert emergency
         * @throws IllegalArgumentException if the brake floor is non-finite or outside the unit interval
         */
        public MonitorOutput(boolean tractionBlocked, double minimumBrake, boolean emergency) {
            this(tractionBlocked, minimumBrake, emergency, false);
        }

        /**
         * Validates a monitor request; a release-at-stop request requires emergency to be asserted.
         *
         * @param tractionBlocked whether to block traction
         * @param minimumBrake finite brake floor from 0 to 1
         * @param emergency whether to assert emergency
         * @param releaseAtStop whether to permit automatic release of this emergency at standstill
         * @throws IllegalArgumentException if the brake floor is non-finite or outside the unit interval,
         * or release at stop is requested without an emergency
         */
        public MonitorOutput {
            if (releaseAtStop && !emergency) throw new IllegalArgumentException("not an emergency");
            if (!Double.isFinite(minimumBrake) || minimumBrake < 0 || minimumBrake > 1)
                throw new IllegalArgumentException("brake");
        }

        /**
         * Creates an ordinary monitor output that requests neither traction inhibition, braking nor
         * emergency. No release-at-stop policy is set.
         *
         * @return a zero brake floor with all three flags clear
         */
        public static MonitorOutput clear() {
            return new MonitorOutput(false, 0, false);
        }
    }

    /**
     * Snapshot of one known device, including retained disconnected protection sources.
     *
     * @param id device identity within its carriage
     * @param label display label recorded for the device
     * @param role cab or monitor input role
     * @param bypassed whether its contribution is currently bypassed
     * @param selected whether its ID is the selected cab ID
     * @param connected whether the circuit currently considers the device connected
     */
    public record DeviceStatus(
            UUID id,
            String label,
            Role role,
            boolean bypassed,
            boolean selected,
            boolean connected) {}

    /**
     * Resolved execution channels and their protection state. Results created by the circuit use a
     * read-only list of contributing monitor IDs. The public record constructor stores the list supplied by its caller.
     *
     * @param controlled whether circuit control is engaged
     * @param mode traction authority mode for the drive backend
     * @param command resolved direction, traction and independent/distributed brakes
     * @param emergency whether an emergency remains in effect
     * @param tractionBlocked whether the circuit inhibits traction
     * @param activeMonitors IDs of contributing protection monitors in encounter order
     */
    public record Resolution(
            boolean controlled,
            TractionMode mode,
            CabCommand command,
            boolean emergency,
            boolean tractionBlocked,
            List<UUID> activeMonitors) {}

    /**
     * Registration metadata for {@link #register}. The role chooses the connection type.
     *
     * @param label display name recorded in device status
     * @param role cab-input or protection-monitor role
     */
    public record Capability(String label, Role role) {}

    /**
     * Pairs a stable carriage ID with its most recently resolved local circuit state.
     *
     * @param carriageId stable carriage identity
     * @param resolution cached local response, before shared actuator arbitration
     */
    public record CarriageOutput(UUID carriageId, Resolution resolution) {}

    /**
     * Physical installation of a cab with the cab's original carriage-local block position.
     *
     * @param id cab device identifier
     * @param location carriage-local installation and current known train route
     * @param facing physical facing in the carriage coordinate system
     */
    public record CabPlacement(
            UUID id, TrainDeviceLocation location, net.minecraft.core.Direction facing) {}

    /**
     * One local execution candidate passed to {@link #combineResolutions}.
     *
     * @param cabAuthority whether the carriage has a connected, selected, unbypassed cab
     * @param resolution local command and protection levels from that carriage
     */
    public record ArbitratedInput(boolean cabAuthority, Resolution resolution) {}

    /**
     * Creates the shared arbitration result for a consist without any controlled inputs.
     *
     * @return an uncontrolled native-mode result with neutral direction, zero demands, and no active monitors
     */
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
     * Combines controlled carriage results for a shared actuator. No controlled input yields
     * {@link #uncontrolledResolution()}; a single controlled input is returned unchanged. With
     * multiple inputs, emergency and traction blocks are combined, distributed brake uses the
     * largest demand, and monitor IDs keep first occurrence. Emergency forces full trainline brake.
     *
     * <p>Exactly one authoritative cab supplies mode, direction, independent brake and requested
     * traction. Multiple authorities block traction and select neutral, retaining the largest independent
     * brake. With no authority, traction and independent brake are zero. A disagreement among the mode
     * sources falls back to native in the zero- or multiple-authority cases.
     *
     * @param inputs ordered carriage candidates; uncontrolled results do not participate
     * @return shared result without changing the supplied candidates
     */
    public static Resolution combineResolutions(List<ArbitratedInput> inputs) {
        return TrainControlGroup.combine(inputs);
    }

    /**
     * Looks up the selected cab's physical placement on this carriage. The connection must still be
     * active, have reported its facing, and be eligible for control.
     *
     * @param location carriage-local device position and current train route
     * @return the current placement, or empty if no eligible selection has a placement
     * @throws IllegalArgumentException if an attached train no longer owns the specified route
     */
    public Optional<CabPlacement> selectedCab(TrainDeviceLocation location) {
        return context(location).selectedPlacement();
    }

    /**
     * Lists connected cab installations with a reported facing on this carriage, including
     * unselected or bypassed cabs.
     *
     * @param location carriage-local device position and current train route
     * @return a read-only snapshot in device encounter order
     * @throws IllegalArgumentException if an attached train no longer owns the specified route
     */
    public List<CabPlacement> cabPlacements(TrainDeviceLocation location) {
        return context(location).installedCabs();
    }

    private final CarriageDeviceManager cds;
    // A detached test/compatibility circuit can model multiple locations without a Train.
    private final Map<UUID, CarriageCircuit> simulated;
    private final CarriageCircuit local = new CarriageCircuit();
    private Resolution execution = uncontrolledResolution();
    private boolean conflict;
    private Resolution requested = uncontrolledResolution();

    /**
     * Returns the contacts of the single local circuit, not an electrical bus shared by the whole
     * train.
     *
     * @return the local analogue contact bank
     * @throws IllegalStateException if an explicit carriage is required
     */
    public CircuitLines lines() {
        return single().lines;
    }

    /**
     * Reads the last local demand before measured actuator feedback is applied.
     *
     * @return requested local resolution
     * @throws IllegalStateException if an explicit carriage is required
     */
    public Resolution demand() {
        return single().resolution;
    }

    /**
     * Refreshes the shared execution result from local applied-brake contacts. Reported positive mass
     * supplies the weight, otherwise one is used. Without measured feedback the requested result is
     * retained. This operation does nothing on a local or detached circuit.
     */
    public void refreshActuators() {
        if (!trainView()) return;
        try {
            readActuators();
        } catch (RuntimeException failure) {
            failControl(failure);
        }
    }

    private void readActuators() {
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
            double carBrake = local.resolution.command().brake();
            if (!local.executionFailed && !local.profileFailed && local.lines.driven(APPLIED_BRAKE)) {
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

    static Resolution withBrake(Resolution demand, double force, boolean blockTraction) {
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

    /**
     * Creates a train view backed by the manager's addressed physical cars. Without an attached train,
     * it instead supports stand-alone and explicitly addressed simulated contexts.
     *
     * @param manager train device manager, or null for detached use
     */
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

    /**
     * Creates the circuit for a carriage manager, restores its Circuit entry, and installs the
     * corresponding save callback on its store. Use the manager's circuit accessor for the installed
     * instance.
     *
     * @param cds owner of the physical store
     * @return new carriage-local circuit
     */
    public static TrainCircuitSystem local(CarriageDeviceManager cds) {
        return new TrainCircuitSystem(cds, cds.store().saved("Circuit"));
    }

    private boolean trainView() {
        return manager != null && manager.getTrain() != null;
    }

    private List<CarriageCircuit> contexts() {
        if (cds != null) return List.of(local);
        if (trainView()) return manager.carriages().stream().map(c -> c.circuit().local).toList();
        return List.copyOf(simulated.values());
    }

    /**
     * Retires live local ownership and resets local braking and execution to uncontrolled when the
     * route is suspended.
     */
    public void invalidateRoute() {
        local.retireLiveOwnership();
        local.carriage = null;
        local.localBrake = 0;
        local.resolution = execution = uncontrolledResolution();
    }

    /**
     * Rebinds the local context to the physical manager's current route; intended for a carriage-local
     * circuit.
     */
    public void rerouted() {
        local.carriage = cds;
        refreshRouting(local, cds.location(BlockPos.ZERO));
    }

    private CarriageCircuit context(TrainDeviceLocation location) {
        if (trainView()) return manager.carriage(location).circuit().context(location);
        if (cds != null) cds.check(location);
        CarriageCircuit result =
                cds != null
                        ? local
                        : simulated.computeIfAbsent(location.carriageId(), id -> new CarriageCircuit());
        if (cds == null || result.location == null) result.relocate(location);
        return result;
    }

    private void refreshRouting(CarriageCircuit c, TrainDeviceLocation location) {
        c.relocate(location);
    }

    private CarriageCircuit single() {
        if (cds != null) return local;
        var contexts = contexts();
        if (contexts.isEmpty() && !trainView()) return local;
        if (contexts.size() != 1)
            throw new IllegalStateException("Explicit carriage location required");
        return contexts.getFirst();
    }

    /**
     * Registers a location-bound attachment using a cab or monitor capability. The returned handle
     * owns this attachment and supersedes a previous handle for the same role and device ID.
     *
     * @param location carriage-local device position and current train route
     * @param id device identifier within the carriage
     * @param capability device role and display label
     * @return a cab connection for {@link Role#CAB}, otherwise a monitor connection
     * @throws IllegalArgumentException if the route is stale or the ID is already recorded with another role
     */
    @Override
    public ITrainDeviceRegistration.Connection register(
            TrainDeviceLocation location, UUID id, Capability capability) {
        return capability.role() == Role.CAB
                ? registerCab(location, id, capability.label())
                : registerMonitor(location, id, capability.label());
    }

    /**
     * Connects a cab to the circuit for its carriage.
     * <p>The train view resolves the address to the currently owned physical carriage before
     * registering.
     *
     * @param location cab position on its current route
     * @param id cab identity
     * @param label display label
     * @return the current connection for this cab
     */
    public CabConnection registerCab(TrainDeviceLocation location, UUID id, String label) {
        if (trainView())
            return manager.carriage(location).circuit().registerCab(location, id, label);
        CarriageCircuit c = context(location);

        var previous = c.cabOwners.get(id);
        if (previous != null && previous.location != null
                && !previous.location.position().equals(location.position())) previous.close();
        return new CabConnection(location, id, c, c.registerCab(id, label));
    }

    /**
     * Connects a protection monitor to the circuit for its carriage. Device identity is local
     * to the carriage. Only the current owner can publish constraints or remove this registration.
     *
     * @param location monitor position on its current route
     * @param id monitor identity
     * @param label display label
     * @return the current connection for this monitor
     */
    public MonitorConnection registerMonitor(TrainDeviceLocation location, UUID id, String label) {
        if (trainView())
            return manager.carriage(location).circuit().registerMonitor(location, id, label);
        CarriageCircuit c = context(location);

        return new MonitorConnection(location, id, c, c.registerMonitor(id, label));
    }

    /**
     * Registers on the sole carriage context; use the location overload for a train with more than one
     * car. A detached compatibility registration does not require a route.
     *
     * @param id cab identity
     * @param label display label
     * @return connection for submitting cab input and releasing the registration
     * @throws IllegalStateException if an explicit carriage location is required
     */
    public CabConnection registerCab(UUID id, String label) {
        if (cds != null || trainView()) return registerCab(single().location, id, label);
        CarriageCircuit c = single();
        return new CabConnection(null, id, c, c.registerCab(id, label));
    }

    /**
     * Registers on the sole carriage context; use the location overload for a train with more than one
     * car. A detached compatibility registration does not require a route.
     *
     * @param id monitor identity
     * @param label display label
     * @return connection for contributing constraints and releasing the registration
     * @throws IllegalStateException if an explicit carriage location is required
     */
    public MonitorConnection registerMonitor(UUID id, String label) {
        if (cds != null || trainView()) return registerMonitor(single().location, id, label);
        CarriageCircuit c = single();
        return new MonitorConnection(null, id, c, c.registerMonitor(id, label));
    }

    /**
     * Owns one cab attachment. A newer registration of the same cab or a transfer of context ownership
     * supersedes the handle. Keep a live handle for physical placement and input publication.
     */
    public final class CabConnection implements ITrainDeviceRegistration.Connection {
        private final TrainDeviceLocation location;
        private final UUID id;
        private final CarriageCircuit context;
        private final long epoch;
        private final CarriageCircuit.CabConnection delegate;
        private boolean closed;

        private CabConnection(TrainDeviceLocation l, UUID id, CarriageCircuit c, CarriageCircuit.CabConnection d) {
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

        /**
         * Reports this cab's carriage-local position with the latest known train ID and carriage
         * index for its context.
         *
         * @return the routed location, or null for a location-free registration
         */
        public TrainDeviceLocation location() {
            return currentLocation();
        }

        /**
         * Identifies the cab across handle replacement.
         *
         * @return the UUID supplied at registration
         */
        public UUID deviceId() {
            return id;
        }

        /**
         * Tests whether this handle is still the current cab owner for its registration epoch.
         *
         * @return true if open, still current and not retired by a route change
         */
        public boolean active() {
            return !closed && context.cabOwners.get(id) == this && epoch == context.epoch;
        }

        /**
         * Records or replaces the physical facing of the current location-bound cab. Replaced, closed
         * and location-free handles leave the placement unchanged.
         *
         * @param facing cab facing in the carriage coordinate system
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
         * <p>An active handle updates the local cab directly, without queuing a carriage event.
         *
         * @param input input to store for this cab
         */
        public void submit(CabInput input) {
            if (closed || context.cabOwners.get(id) != this || epoch != context.epoch) return;
            delegate.submit(Objects.requireNonNull(input));
        }

        /**
         * Releases the placement and attachment only while this handle still owns them. Closing an expired
         * or superseded handle cannot remove its replacement.
         */
        @Override
        public void close() {
            if (!closed && epoch == context.epoch && context.cabOwners.remove(id, this)) {
                context.placements.remove(id);
                delegate.close();
            }
            closed = true;
        }
    }

    /**
     * Owns one monitor attachment. A newer registration for the same monitor or a transfer of its
     * carriage context supersedes the handle. Publish protection levels through the current handle.
     */
    public final class MonitorConnection implements ITrainDeviceRegistration.Connection {
        private final TrainDeviceLocation location;
        private final UUID id;
        private final CarriageCircuit context;
        private final long epoch;
        private final CarriageCircuit.MonitorConnection delegate;
        private boolean closed;

        private MonitorConnection(
                TrainDeviceLocation l, UUID id, CarriageCircuit c, CarriageCircuit.MonitorConnection d) {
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

        /**
         * Reports this monitor's carriage-local position with the latest known train ID and carriage
         * index for its context.
         *
         * @return the routed location, or null for a location-free registration
         */
        public TrainDeviceLocation location() {
            return currentLocation();
        }

        /**
         * Tests whether this handle is still the current monitor owner for its registration epoch.
         *
         * @return true if open, still current and not retired by a route change
         */
        public boolean active() {
            return !closed && context.monitorOwners.get(id) == this && epoch == context.epoch;
        }

        /**
         * Identifies the monitor across handle replacement.
         *
         * @return the UUID supplied at registration
         */
        public UUID deviceId() {
            return id;
        }

        /**
         * Publishes the monitor's latest constraints for circuit resolution. Calls through expired,
         * closed or replaced connections are ignored.
         * <p>An active handle updates the local monitor directly, without queuing a carriage event.
         *
         * @param output constraints to store for this monitor
         */
        public void drive(MonitorOutput output) {
            if (closed || context.monitorOwners.get(id) != this || epoch != context.epoch) return;
            delegate.drive(Objects.requireNonNull(output));
        }

        /**
         * Releases the attachment only while this handle still owns it. Closing an expired or superseded
         * handle cannot disconnect its replacement.
         */
        @Override
        public void close() {
            if (!closed && epoch == context.epoch && context.monitorOwners.remove(id, this)) {
                delegate.close();
            }
            closed = true;
        }
    }

    /**
     * Selects a connected cab and engages this carriage circuit. A bypassed cab can remain
     * selected; it supplies no authority while bypassed.
     *
     * @param l carriage-local device position and current train route
     * @param id registered, connected cab identifier
     * @throws IllegalArgumentException if the route is stale or the ID is not a connected cab
     */
    public void selectCab(TrainDeviceLocation l, UUID id) {
        context(l).selectCab(id);
    }

    /**
     * Clears the selected cab for the carriage. Its devices stay registered and an already
     * engaged circuit retains its control state.
     *
     * @param l carriage-local device position and current train route
     * @throws IllegalArgumentException if an attached train no longer owns the specified route
     */
    public void releaseCab(TrainDeviceLocation l) {
        context(l).releaseCab();
    }

    /**
     * Changes whether the specified device contributes during evaluation. Bypass leaves cab selection
     * and stored emergency latches intact; restoring participation can reapply a retained fault.
     *
     * @param l carriage-local device position and current train route
     * @param id known cab or monitor identifier
     * @param value true to bypass the device; false to include it
     * @throws IllegalArgumentException if the route is stale or the device ID is unknown
     */
    public void setBypassed(TrainDeviceLocation l, UUID id, boolean value) {
        context(l).setBypassed(id, value);
    }

    /**
     * Selects the traction backend and engages the carriage circuit. The selected mode is
     * independent of cab selection and braking constraints.
     *
     * @param l carriage-local device position and current train route
     * @param value requested traction mode
     * @throws IllegalArgumentException if an attached train no longer owns the specified route
     * @throws NullPointerException if the mode is null
     */
    public void setTractionMode(TrainDeviceLocation l, TractionMode value) {
        context(l).setTractionMode(value);
    }

    /**
     * Selects the registered profile that contributes additional constraints on the next
     * evaluation of this carriage.
     *
     * @param l carriage-local device position and current train route
     * @param id identifier registered with {@link TrainCircuitProfiles}
     * @throws IllegalArgumentException if the route is stale or the profile ID is not registered
     */
    public void selectProfile(TrainDeviceLocation l, ResourceLocation id) {
        context(l).selectProfile(id);
    }

    /**
     * Reads the selected protection profile for the specified carriage.
     *
     * @param l carriage-local device position and current train route
     * @return the carriage profile identifier, initially {@link TrainCircuitProfiles#BASIC}
     * @throws IllegalArgumentException if an attached train no longer owns the specified route
     */
    public ResourceLocation profileId(TrainDeviceLocation l) {
        return context(l).profileId();
    }

    /**
     * Reads the configured traction path for one carriage.
     *
     * @param l carriage-local device position and current train route
     * @return local traction mode, initially {@link TractionMode#LATTICE}
     * @throws IllegalArgumentException if an attached train no longer owns the specified route
     */
    public TractionMode tractionMode(TrainDeviceLocation l) {
        return context(l).tractionMode();
    }

    /**
     * Attempts a local manual latch reset at proved standstill with zero selected-cab traction.
     * Connected devices must withdraw their emergency; eligible automatic trips have a separate
     * release-at-stop path.
     *
     * @param l address of the circuit to reset
     */
    public void resetEmergency(TrainDeviceLocation l) {
        context(l).resetEmergency();
    }

    /**
     * Lists the current and retained device records for the carriage.
     *
     * @param l carriage-local device position and current train route
     * @return a read-only status snapshot in device encounter order
     * @throws IllegalArgumentException if an attached train no longer owns the specified route
     */
    public List<DeviceStatus> devices(TrainDeviceLocation l) {
        return context(l).devices();
    }

    /**
     * Reads this car's local resolution, including applied-brake feedback if that line is driven.
     *
     * @param l address of the physical circuit
     * @return latest local output, not the train-wide actuator summary
     */
    public Resolution resolution(TrainDeviceLocation l) {
        return context(l).resolution();
    }

    /**
     * Checks live cab eligibility, independently of the most recent execution snapshot.
     *
     * @param l carriage-local device position and current train route
     * @return true if the selected device is a connected cab that is not bypassed
     * @throws IllegalArgumentException if an attached train no longer owns the specified route
     */
    public boolean hasCabAuthority(TrainDeviceLocation l) {
        return context(l).hasActiveSelectedCab();
    }

    /**
     * A consist summary must never be re-applied to individual physical bodies.
     * <p>Returns the addressed circuit's local output, including any applied-brake feedback; it never
     * substitutes the consist-wide command.
     *
     * @param l address of the receiving carriage
     * @return local execution resolution
     */
    public Resolution effectiveResolution(TrainDeviceLocation l) {
        return context(l).resolution();
    }

    /**
     * Looks up a current carriage's output by stable ID. A missing carriage yields an uncontrolled
     * resolution, not shared brake demand.
     *
     * @param id physical carriage identifier
     * @return the carriage's local resolution or the uncontrolled result
     */
    public Resolution output(UUID id) {
        if (trainView()) {
            var car = manager.findCarriage(id);
            return car == null ? uncontrolledResolution() : car.circuit().resolution();
        }
        CarriageCircuit c = cds == null ? simulated.get(id) : cds.id().equals(id) ? local : null;
        return c == null ? uncontrolledResolution() : c.resolution();
    }

    /**
     * Reads the brake magnitude from the addressed car's own output; an unknown carriage has no brake
     * demand.
     *
     * @param carriageId physical carriage identifier
     * @return brake magnitude of the local execution command
     */
    public double carriageBrake(UUID carriageId) {
        return output(carriageId).command().brake();
    }

    /**
     * Selects a connected cab in the sole circuit and engages that circuit.
     *
     * @param id registered, connected cab identifier
     * @throws IllegalStateException if the system requires an explicit carriage location
     * @throws IllegalArgumentException if the ID is not a connected cab
     */
    public void selectCab(UUID id) {
        single().selectCab(id);
    }

    /**
     * Clears the sole circuit's selection while keeping its registrations and engagement state.
     *
     * @throws IllegalStateException if the system requires an explicit carriage location
     */
    public void releaseCab() {
        single().releaseCab();
    }

    /**
     * Enables or bypasses a known device in the sole circuit while retaining its stored latches.
     *
     * @param id known cab or monitor identifier
     * @param value true to bypass; false to include
     * @throws IllegalStateException if the system requires an explicit carriage location
     * @throws IllegalArgumentException if the device ID is unknown
     */
    public void setBypassed(UUID id, boolean value) {
        single().setBypassed(id, value);
    }

    /**
     * Selects the drive path for the sole circuit and engages it.
     *
     * @param value requested traction mode
     * @throws IllegalStateException if the system requires an explicit carriage location
     * @throws NullPointerException if the mode is null
     */
    public void setTractionMode(TractionMode value) {
        single().setTractionMode(value);
    }

    /**
     * Selects the protection profile for the next evaluation of the sole circuit.
     *
     * @param id registered profile identifier
     * @throws IllegalStateException if the system requires an explicit carriage location
     * @throws IllegalArgumentException if the profile ID is unknown
     */
    public void selectProfile(ResourceLocation id) {
        single().selectProfile(id);
    }

    /**
     * Reads the selected protection profile of the sole circuit.
     *
     * @return the configured profile identifier
     * @throws IllegalStateException if the system requires an explicit carriage location
     */
    public ResourceLocation profileId() {
        return single().profileId();
    }

    /**
     * Reads the traction backend selected in the sole circuit.
     *
     * @return the configured local traction mode
     * @throws IllegalStateException if the system requires an explicit carriage location
     */
    public TractionMode tractionMode() {
        return single().tractionMode();
    }

    /**
     * Attempts the stopped, zero-traction latch reset for the sole circuit using the same
     * conditions as {@link #resetEmergency(TrainDeviceLocation)}.
     *
     * @throws IllegalStateException if the system requires an explicit carriage location
     */
    public void resetEmergency() {
        single().resetEmergency();
    }

    /**
     * Lists known devices of the sole circuit, including retained disconnected faults.
     *
     * @return a read-only status snapshot in device encounter order
     * @throws IllegalStateException if the system requires an explicit carriage location
     */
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

    /**
     * Offers a fallback speed to the available carriage contexts. External native carriers and
     * Loconautics shadows supply their own measurement, so the train field is not accepted as proof of
     * speed there.
     *
     * @param speed train speed in blocks per tick
     */
    public void observeSpeed(double speed) {
        double actual = nativeSpeedRequired() ? Double.NaN : speed;
        if (cds == null && !trainView()) local.observeSpeed(actual);
        for (var c : contexts()) c.observeSpeed(actual);
    }

    /**
     * Offers a fallback speed to the addressed local circuit. A finite reading on its speed contact
     * takes precedence when standstill is checked.
     *
     * @param l address of the physical circuit
     * @param speed fallback speed in blocks per tick
     */
    public void observeSpeed(TrainDeviceLocation l, double speed) {
        context(l).observeSpeed(speed);
    }

    /**
     * Lists instantiated carriage contexts and their latest local results, not a duplicated shared
     * actuator command.
     *
     * @return unmodifiable list of local results in current context order
     */
    public List<CarriageOutput> outputs() {
        return contexts().stream()
                .map(c -> new CarriageOutput(c.location.carriageId(), c.resolution()))
                .toList();
    }

    /**
     * Reports conflicts recorded by the last resolve pass. On a train these mean multiple eligible
     * cabs in a connected control group, not merely cabs on disconnected groups.
     *
     * @return the physical carriage's own control group conflict, or any group conflict on a train view
     */
    public boolean sharedExecutionConflict() {
        return cds != null ? local.controlConflict : conflict;
    }

    /**
     * Tests whether a local automatic trip requires the traction handle to return to zero. A train
     * view reports whether any of its indexed cars requires that reset.
     *
     * @return whether a traction reset is outstanding
     */
    public boolean tractionResetRequired() {
        if (cds != null) return local.tractionResetRequired;
        if (!trainView() && simulated.isEmpty()) return local.tractionResetRequired;
        return contexts().stream().anyMatch(c -> c.tractionResetRequired);
    }

    /**
     * Reads the last shared execution result on a train view or the car's own result on a physical
     * circuit.
     *
     * @return current execution resolution
     */
    public Resolution resolution() {
        return cds == null ? execution : local.resolution();
    }

    /** True when the connected control group has more than one active local cab. */
    public boolean controlConflict(TrainDeviceLocation address) {
        return context(address).controlConflict;
    }

    /** True when this car is receiving the handles of a different powered car. */
    public boolean following(TrainDeviceLocation address) {
        return context(address).following;
    }

    /** True while this car's additional protection computation is unavailable. */
    public boolean protectionFault(TrainDeviceLocation address) {
        var car = context(address);
        return car.profileFailed || car.executionFailed;
    }

    /**
     * Gather all local requests before resolving any receiver. Only the shared actuator uses the
     * summary.
     * <p>On a train, adjacent cars form groups through the installed control connections. One group
     * can share a master; ambiguous masters suppress traction. The shared actuator result is refreshed
     * from local feedback without copying it to individual carriages.
     *
     * @return shared execution on the train view, or the local resolution on a carriage circuit
     */
    public Resolution resolve() {
        if (cds != null) {
            cds.trainManager().circuit().resolve();
            return local.resolution();
        }
        try {
            return resolveAll();
        } catch (RuntimeException failure) {
            return failControl(failure);
        }
    }

    private Resolution failControl(RuntimeException failure) {
        var cars = contexts();
        if (cars.isEmpty() && simulated != null) cars = List.of(local);
        if (cars.stream().noneMatch(car -> car.executionFailed))
            LOGGER.error("Train control failed, traction inhibited", failure);
        var outputs = new ArrayList<ArbitratedInput>();
        for (var car : cars) {
            car.failControl();
            outputs.add(new ArbitratedInput(car.hasActiveSelectedCab(), car.resolution));
        }
        return execution = requested = combineResolutions(outputs);
    }

    private Resolution resolveAll() {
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
            var masters = contexts.stream().filter(CarriageCircuit::hasActiveSelectedCab).toList();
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

    private void resolveGroup(List<CarriageCircuit> group, List<ArbitratedInput> outputs) {
        var requests = new ArrayList<TrainControlGroup.LocalCab>();
        for (var c : group) {
            if (!c.hasActiveSelectedCab()) continue;
            requests.add(c.handle());
        }
        var command = TrainControlGroup.arbitrate(requests);
        conflict |= command.conflict();
        boolean failed = false;
        for (var car : group) {
            car.apply(command);
            failed |= car.profileFailed;
        }
        // A powered follower must not keep applying the unfiltered handle when its master
        // could not compute the protection constraints. Independent groups remain independent.
        for (var car : group) {
            if (failed) car.inhibitGroupTraction();
            if (car.resolution.controlled())
                outputs.add(new ArbitratedInput(car.location.carriageId().equals(command.master()), car.resolution));
        }
    }

    /**
     * Writes available carriage contexts by stable ID. An unaddressed stand-alone context uses the
     * flat representation; train saves normally persist physical circuits in their carriage stores.
     *
     * @param tag target circuit payload
     */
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

    /**
     * Restores matching physical cars by ID or rebuilds detached simulation contexts. The train view
     * does not retain unknown car IDs as live circuits. Existing local registrations are retired
     * before restoration.
     *
     * @param tag saved circuit payload
     * @param version stored circuit schema version
     */
    @Override
    protected void readData(CompoundTag tag, int version) {
        for (var c : contexts()) c.retireLiveOwnership();
        if (simulated != null) simulated.clear();
        for (Tag entry : tag.getList("Carriages", Tag.TAG_COMPOUND)) {
            CompoundTag saved = (CompoundTag) entry;
            var id = saved.getUUID("CarriageId");
            if (simulated != null) {
                var context = new CarriageCircuit();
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
}

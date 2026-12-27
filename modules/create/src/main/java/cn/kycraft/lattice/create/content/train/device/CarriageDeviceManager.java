package cn.kycraft.lattice.create.content.train.device;

import cn.kycraft.lattice.create.compat.createconsist.CarriageDeviceState;
import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;
import cn.kycraft.lattice.create.content.train.drive.TrainDrivingControl;
import cn.kycraft.lattice.create.content.train.drive.TrainDynamicsSystem;
import cn.kycraft.lattice.create.content.train.security.CarriageEventBus;
import cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem;
import cn.kycraft.lattice.create.registration.train.CarriageSystemReg;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.Train;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

import java.util.*;
import java.util.function.Consumer;

/**
 * The physical carriage store owns this manager and its installed systems. A new train route can
 * reuse them; a suspended manager has no train route.
 */
public final class CarriageDeviceManager {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
    private final UUID id;
    private final CarriageDeviceState.Store store;
    private final Map<CarriageSystemReg<?>, CarriageDeviceSystem> systems = new LinkedHashMap<>();
    private List<CarriageDeviceSystem> activeSystems = List.of();
    private List<CarriageDeviceSystem> cycle = List.of();
    private long cycleTick = Long.MIN_VALUE;
    private final TrainSecuritySystem security;
    private final TrainCircuitSystem circuit;
    private final CarriageEventBus information;
    private TrainDrivingControl drivingControl;
    private TrainDeviceManager train;
    private Carriage carriage;
    private int index;
    private long lastInputs = Long.MIN_VALUE;
    private long lastMonitors = Long.MIN_VALUE;
    private long lastTick = Long.MIN_VALUE;
    private TrainDynamicsSystem.CarEquipment equipment;

    CarriageDeviceManager(
            TrainDeviceManager train,
            Carriage carriage,
            int index,
            UUID id,
            CarriageDeviceState.Store store) {
        this.id = id;
        this.store = store;
        this.train = train;
        this.carriage = carriage;
        this.index = index;
        information = new CarriageEventBus(id);
        security = TrainSecuritySystem.local(this);
        circuit = TrainCircuitSystem.local(this);
        circuit.lines().provideSpeed(security::sampledSpeed, security::requiresSample);
    }

    void bind(TrainDeviceManager next, Carriage physical, int newIndex) {
        if (train == next && carriage == physical && index == newIndex) return;
        if (train != null && (train != next || carriage != physical)) unbind(train);
        train = next;
        carriage = physical;
        index = newIndex;
        information.discardPending();
        security.rerouted();
        circuit.rerouted();
        each(CarriageDeviceSystem::rerouted);
    }

    void unbind(TrainDeviceManager previous) {
        if (train != previous) return;
        drivingControl = null;
        equipment = null;
        circuit.invalidateRoute();
        information.discardPending();
        security.invalidateRoute();
        each(CarriageDeviceSystem::suspended);
        previous.markConsistDirty();
        train = null;
    }

    boolean attachedTo(TrainDeviceManager manager) {
        return train == manager;
    }

    /**
     * Identifies the physical carriage independently of its current train index.
     *
     * @return stable carriage UUID
     */
    public UUID id() {
        return id;
    }

    /**
     * Reads the last assigned index in physical train order; this value alone does not prove
     * attachment.
     *
     * @return zero-based carriage index
     */
    public int index() {
        return index;
    }

    /**
     * Returns the Create carriage currently recorded for this physical store; a replacement mirror can
     * change this reference.
     *
     * @return last bound carriage object
     */
    public Carriage carriage() {
        return carriage;
    }

    /**
     * Returns the backing store, not a copy of its contents.
     *
     * @return this physical carriage's persistent store
     */
    public CarriageDeviceState.Store store() {
        return store;
    }

    /** Checks an address without dereferencing a train after detach or a stale routing change. */
    public boolean ownsRoute(TrainDeviceLocation address) {
        return train != null && location(address.position()).sameRouting(address);
    }


    /**
     * Obtains the manager for the currently attached train.
     *
     * @return current train manager
     * @throws NullPointerException if the carriage has no attached train manager
     */
    public TrainDeviceManager trainManager() {
        return Objects.requireNonNull(train, "Detached carriage");
    }

    /**
     * Obtains the Create train through the current route.
     *
     * @return the currently owning train
     * @throws NullPointerException if the carriage is detached
     */
    public Train getTrain() {
        return trainManager().getTrain();
    }

    /**
     * Returns this carriage's acquisition service, whose selected provider feeds its local circuit.
     *
     * @return the carriage-owned security system
     */
    public TrainSecuritySystem security() {
        return security;
    }

    /**
     * Returns the separate local information bus. Use circuit lines, not this bus, for actuator
     * control.
     *
     * @return the carriage's information bus
     */
    public CarriageEventBus information() {
        return information;
    }

    /**
     * Returns the circuit that owns this car's analogue lines and resolves its local inputs.
     *
     * @return the carriage-owned circuit
     */
    public TrainCircuitSystem circuit() {
        return circuit;
    }

    /**
     * Obtains the driving facade over this car's circuit; the cached facade is discarded on
     * suspension.
     *
     * @return the current local driving facade
     */
    public TrainDrivingControl drivingControl() {
        if (drivingControl == null) drivingControl = new TrainDrivingControl(circuit);
        return drivingControl;
    }

    /**
     * Installs the most recent physical equipment report; suspension clears it.
     *
     * @param equipment non-null per-car mass and power equipment report
     */
    public void reportDynamics(TrainDynamicsSystem.CarEquipment equipment) {
        this.equipment = Objects.requireNonNull(equipment);
    }

    /**
     * Reads the most recent dynamics report without synthesizing equipment for an unreported carriage.
     *
     * @return the reported equipment, or null before a report or after suspension
     */
    public TrainDynamicsSystem.CarEquipment equipment() {
        return equipment;
    }

    /**
     * Builds a location from the current train ID, physical index and stable carriage identity.
     *
     * @param pos carriage-local block position
     * @return address for the current route
     * @throws NullPointerException if the carriage is detached
     */
    public TrainDeviceLocation location(BlockPos pos) {
        return new TrainDeviceLocation(getTrain().id, index, id, pos);
    }

    /**
     * Rejects an address unless the train ID, index and physical carriage ID match the current
     * attachment. It does not validate the block position.
     *
     * @param address address to validate
     * @throws IllegalArgumentException if the carriage is detached or the supplied route is stale
     */
    public void check(TrainDeviceLocation address) {
        if (!id.equals(address.carriageId())
                || index != address.carriageIndex()
                || train == null
                || !getTrain().id.equals(address.trainId()))
            throw new IllegalArgumentException("Stale carriage address");
    }

    void initialize() {
        for (var type : CarriageSystemReg.initial()) {
            try {
                getOrCreateSystem(type);
            } catch (RuntimeException failure) {
                // The individual failure has been recorded. Keep loading the remaining systems.
            }
        }
    }

    /**
     * Looks up an installed system without instantiating it.
     *
     * @param <T> carriage system type
     * @param type descriptor used as the lookup key; this lookup does not check registration
     * @return the installed instance, or null
     */
    @SuppressWarnings("unchecked")
    public <T extends CarriageDeviceSystem> T getSystem(CarriageSystemReg<T> type) {
        return (T) systems.get(type);
    }

    /**
     * Reuses the installed instance, or constructs one, loads its saved compound, and registers its
     * save hook with the store.
     *
     * @param <T> carriage system type
     * @param type descriptor that creates the system and supplies its save key
     * @return the installed system
     * @throws IllegalStateException if the descriptor is not registered under its ID
     */
    public <T extends CarriageDeviceSystem> T getOrCreateSystem(CarriageSystemReg<T> type) {
        T current = getSystem(type);
        if (current != null) return current;
        T created;
        String key = type.id().toString();
        try {
            created = type.instantiate(this);
            created.loadCarriage(store.saved(key));
            store.failure(key, "load", null);
        } catch (RuntimeException failure) {
            store.failure(key, "load", failure);
            throw failure;
        }
        systems.put(type, created);
        activeSystems = List.copyOf(systems.values());
        store.persist(
                key,
                () -> {
                    var data = new CompoundTag();
                    created.saveCarriage(data);
                    return data;
                });
        return created;
    }

    private void each(Consumer<CarriageDeviceSystem> operation) {
        each(activeSystems, operation);
    }

    private void each(List<CarriageDeviceSystem> roster, Consumer<CarriageDeviceSystem> operation) {
        for (var system : roster) {
            try {
                operation.accept(system);
            } catch (RuntimeException e) {
                LOGGER.error("Carriage {} system {} failed", id, system.getClass(), e);
            }
        }
    }

    void beginCycle(long tick) {
        if (cycleTick == tick) return;
        cycle = activeSystems;
        cycleTick = tick;
    }

    void inputs(Level level, long tick) {
        if (lastInputs == tick) return;
        beginCycle(tick);
        lastInputs = tick;
        each(cycle, s -> s.scan(level));
        each(cycle, s -> s.updateInputs(level));
    }

    void monitors(Level level, long tick) {
        if (lastMonitors == tick) return;
        lastMonitors = tick;
        each(cycle, s -> s.updateMonitors(level));
    }

    private long lastActuation = Long.MIN_VALUE;

    /**
     * Looks up the adjacent physical carriage in this train's current order; this is not a test for an
     * electrical connection.
     *
     * @param leading true for the preceding index, false for the following index
     * @return adjacent manager, or null at the end of the consist or while detached
     */
    public CarriageDeviceManager neighbour(boolean leading) {
        if (train == null) return null;
        var cars = train.carriages();
        int next = index + (leading ? -1 : 1);
        return next < 0 || next >= cars.size() ? null : cars.get(next);
    }

    void prepareActuation(long tick) {
        if (lastActuation != tick) each(cycle, s -> s.prepareActuation(tick));
    }

    void exchange(long tick) {
        if (lastActuation != tick) each(cycle, s -> s.exchange(tick));
    }

    void actuate(long tick) {
        if (lastActuation == tick) return;
        lastActuation = tick;
        each(cycle, s -> s.actuate(tick));
        information.dispatch(tick);
    }

    void tick(Level level) {
        if (lastTick == level.getGameTime()) return;
        beginCycle(level.getGameTime());
        lastTick = level.getGameTime();
        each(cycle, s -> s.tick(level));
    }

    void disassemble(Direction direction, BlockPos pos) {
        each(s -> s.notifyDisassemble(direction, pos));
    }
}

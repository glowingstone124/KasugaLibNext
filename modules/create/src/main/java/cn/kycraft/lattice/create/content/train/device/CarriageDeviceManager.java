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

/** Owned by the carriage's persistent store. Only its address changes on a consist edit. */
public final class CarriageDeviceManager {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
    private final UUID id;
    private final CarriageDeviceState.Store store;
    private final Map<CarriageSystemReg<?>, CarriageDeviceSystem> systems = new LinkedHashMap<>();
    private List<CarriageDeviceSystem> activeSystems = List.of();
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
        circuit.lines()
                .provide(
                        cn.kycraft.lattice.create.content.train.circuit.CircuitLines.SPEED,
                        security::sampledSpeed);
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

    public UUID id() {
        return id;
    }

    public int index() {
        return index;
    }

    public Carriage carriage() {
        return carriage;
    }

    public CarriageDeviceState.Store store() {
        return store;
    }

    public TrainDeviceManager trainManager() {
        return Objects.requireNonNull(train, "Detached carriage");
    }

    public Train getTrain() {
        return trainManager().getTrain();
    }

    public TrainSecuritySystem security() {
        return security;
    }

    /** Local readouts from this vehicle. Not a route for commanding actuators. */
    public CarriageEventBus information() {
        return information;
    }

    public TrainCircuitSystem circuit() {
        return circuit;
    }

    public TrainDrivingControl drivingControl() {
        if (drivingControl == null) drivingControl = new TrainDrivingControl(circuit);
        return drivingControl;
    }

    public void reportDynamics(TrainDynamicsSystem.CarEquipment equipment) {
        this.equipment = Objects.requireNonNull(equipment);
    }

    public TrainDynamicsSystem.CarEquipment equipment() {
        return equipment;
    }

    public TrainDeviceLocation location(BlockPos pos) {
        return new TrainDeviceLocation(getTrain().id, index, id, pos);
    }

    public void check(TrainDeviceLocation address) {
        if (!id.equals(address.carriageId())
                || index != address.carriageIndex()
                || train == null
                || !getTrain().id.equals(address.trainId()))
            throw new IllegalArgumentException("Stale carriage address");
    }

    void initialize() {
        for (var type : CarriageSystemReg.initial()) getOrCreateSystem(type);
    }

    @SuppressWarnings("unchecked")
    public <T extends CarriageDeviceSystem> T getSystem(CarriageSystemReg<T> type) {
        return (T) systems.get(type);
    }

    public <T extends CarriageDeviceSystem> T getOrCreateSystem(CarriageSystemReg<T> type) {
        T current = getSystem(type);
        if (current != null) return current;
        T created = type.instantiate(this);
        String key = type.id().toString();
        created.loadCarriage(store.saved(key));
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
        for (var system : activeSystems) {
            try {
                operation.accept(system);
            } catch (RuntimeException e) {
                LOGGER.error("Carriage {} system {} failed", id, system.getClass(), e);
            }
        }
    }

    void inputs(Level level, long tick) {
        if (lastInputs == tick) return;
        lastInputs = tick;
        each(s -> s.scan(level));
        each(s -> s.updateInputs(level));
    }

    void monitors(Level level, long tick) {
        if (lastMonitors == tick) return;
        lastMonitors = tick;
        each(s -> s.updateMonitors(level));
    }

    private long lastActuation = Long.MIN_VALUE;

    public CarriageDeviceManager neighbour(boolean leading) {
        if (train == null) return null;
        var cars = train.carriages();
        int next = index + (leading ? -1 : 1);
        return next < 0 || next >= cars.size() ? null : cars.get(next);
    }

    void prepareActuation(long tick) {
        if (lastActuation != tick) each(s -> s.prepareActuation(tick));
    }

    void exchange(long tick) {
        if (lastActuation != tick) each(s -> s.exchange(tick));
    }

    void actuate(long tick) {
        if (lastActuation == tick) return;
        lastActuation = tick;
        each(s -> s.actuate(tick));
        information.dispatch(tick);
    }

    void tick(Level level) {
        if (lastTick == level.getGameTime()) return;
        lastTick = level.getGameTime();
        each(s -> s.tick(level));
    }

    void disassemble(Direction direction, BlockPos pos) {
        each(s -> s.notifyDisassemble(direction, pos));
    }
}

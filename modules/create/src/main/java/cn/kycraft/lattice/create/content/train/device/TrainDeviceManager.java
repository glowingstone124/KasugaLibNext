package cn.kycraft.lattice.create.content.train.device;

import cn.kycraft.lattice.create.compat.createconsist.CarriageDeviceState;
import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblies;
import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.create.content.train.device.sync.TrainDeviceSyncManager;
import cn.kycraft.lattice.create.content.train.drive.TrainDrivingControl;
import cn.kycraft.lattice.structure.Pair;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.contraptions.AbstractContraptionEntity;
import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import com.simibubi.create.content.trains.entity.Carriage;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import org.slf4j.Logger;

import java.util.*;

import javax.annotation.Nullable;

/**
 * Owns train-level systems and indexes the physical carriages' store-owned managers. Use {@link
 * #getOrCreateSystem(TrainDeviceSystemType)} for train registrations and {@link
 * #carriage(TrainDeviceLocation)} for an addressed car.
 */
public class TrainDeviceManager {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * Interval in milliseconds between detailed failure reports for the same device type and
     * callback on this manager. Repeated failures within the interval are logged at debug level.
     */
    public static final long FAILURE_LOG_INTERVAL_MILLIS = 60_000L;

    /** Train NBT key holding the compound list of serialized device systems. */
    public static final String TAG_SYSTEMS = "TrainDeviceSystems";
    /** Key within a system entry containing its registered namespaced type ID. */
    public static final String TAG_SYSTEM_TYPE = "Type";
    /** Train NBT key for the format of the manager's system list. */
    public static final String TAG_FORMAT = "TrainDeviceSystemsFormat";
    /** Manager-level format written alongside the device list, separate from each system's schema version. */
    public static final int CURRENT_FORMAT = 1;

    private final Train train;
    private Map<UUID, CarriageDeviceManager> byCarriage = Map.of();
    private List<CarriageDeviceManager> ordered = List.of();

    /**
     * A train-level device may implement this hook to report which carriages share a control
     * connection. Adjacent physical order alone is not proof of a connection.
     */
    public interface TrainLines {
        /**
         * Reports a physical control path provided by this transport.
         *
         * @param a first carriage identity
         * @param b second carriage identity
         * @return true if the transport connects these cars for control
         */
        boolean controlConnected(UUID a, UUID b);
    }

    /**
     * Checks equality against the current index, or asks installed train systems implementing
     * TrainLines until one reports a connection.
     *
     * @param a first carriage identity
     * @param b second carriage identity
     * @return whether an identical indexed car or a reporting transport establishes connectivity
     */
    public boolean controlConnected(UUID a, UUID b) {
        if (a.equals(b)) return findCarriage(a) != null;
        for (var system : systems.values())
            if (system instanceof TrainLines lines && lines.controlConnected(a, b)) return true;
        return false;
    }

    /**
     * Returns the immutable ordered list of indexed physical carriage managers. A dirty consist or
     * count change on an attached train first triggers remapping.
     *
     * @return indexed carriages in physical order
     */
    public List<CarriageDeviceManager> carriages() {
        if (train != null && (consistDirty || ordered.size() != train.carriages.size()))
            remapConsistIfNeeded();
        return ordered;
    }

    /**
     * Looks up a physical carriage manager by stable identity after checking the current index.
     *
     * @param id physical carriage UUID
     * @return indexed manager, or null if not indexed
     */
    @Nullable
    public CarriageDeviceManager findCarriage(UUID id) {
        carriages();
        return byCarriage.get(id);
    }

    /**
     * Resolves a stable ID and checks the train, index and physical carriage against the supplied
     * address.
     *
     * @param address route and local block position to validate
     * @return the currently indexed carriage manager
     * @throws IllegalArgumentException if the carriage is unknown or the train ID or index is stale
     */
    public CarriageDeviceManager carriage(TrainDeviceLocation address) {
        var cds = findCarriage(address.carriageId());
        if (cds == null) throw new IllegalArgumentException("Unknown carriage");
        cds.check(address);
        return cds;
    }

    /**
     * Suspends only the manager matching this exact Create carriage object, not its siblings or the
     * entire train.
     *
     * @param carriage physical carriage whose native body disappeared
     */
    public void suspendCarriage(Carriage carriage) {
        for (var cds : ordered) {
            if (cds.carriage() == carriage) cds.unbind(this);
        }
    }

    private void indexCarriages(List<UUID> ids) {
        boolean unchanged = ordered.size() == ids.size();
        for (int i = 0; unchanged && i < ids.size(); i++) {
            var car = train.carriages.get(i);
            unchanged =
                    ordered.get(i).attachedTo(this)
                            && ordered.get(i).carriage() == car
                            && ordered.get(i).id().equals(ids.get(i))
                            && ordered.get(i).store()
                                    == ((CarriageDeviceState) car).lattice$deviceState()
                            && ordered.get(i).store().owns(ordered.get(i));
        }
        if (unchanged) return;
        var indexed = new LinkedHashMap<UUID, CarriageDeviceManager>();
        for (int i = 0; i < ids.size(); i++) {
            var car = train.carriages.get(i);
            var id = ids.get(i);
            var store = ((CarriageDeviceState) car).lattice$deviceState();
            int index = i;
            var cds = store.manager(() -> new CarriageDeviceManager(this, car, index, id, store));
            indexed.put(id, cds);
        }
        for (var previous : ordered)
            if (indexed.get(previous.id()) != previous) previous.unbind(this);
        byCarriage = indexed;
        ordered = List.copyOf(indexed.values());
        preparedControlTick = Long.MIN_VALUE;
        for (int i = 0; i < ordered.size(); i++)
            ordered.get(i).bind(this, train.carriages.get(i), i);
        for (var cds : ordered) cds.initialize();
    }

    private TrainDrivingControl drivingControl;
    private cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem fallbackCircuit;
    private cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem fallbackSecurity;
    private long preparedControlTick = Long.MIN_VALUE;
    private boolean preparingControl;

    private List<Runnable> pendingAxles;

    /**
     * Reports whether axle notifications are currently being captured during a motion update.
     *
     * @return true inside the active {@link #collectAxlePassages(Runnable)} collection scope
     */
    public boolean isCollectingAxles() {
        return pendingAxles != null;
    }

    /**
     * Runs the motion callback immediately and captures the axle-passage notifications it
     * would deliver. A backend can run the returned callbacks in order after it commits motion,
     * or discard them when it rolls back. A nested collection has its own list and restores
     * the outer collection on return or failure.
     *
     * @param motion motion update that can call {@link #notifyAxlePassage(AxlePassageSensor, boolean)}
     * @return the newly collected callbacks in encounter order, ready for the caller to execute
     */
    public List<Runnable> collectAxlePassages(Runnable motion) {
        var previous = pendingAxles;
        pendingAxles = new ArrayList<>();
        try {
            motion.run();
            return pendingAxles;
        } finally {
            pendingAxles = previous;
        }
    }

    /**
     * Delivers a crossing immediately, or appends a callback to the active motion collection.
     *
     * @param sensor wayside sensor to notify
     * @param towardsPrimary traversal direction supplied to the sensor
     */
    public void notifyAxlePassage(AxlePassageSensor sensor, boolean towardsPrimary) {
        if (pendingAxles == null) sensor.onAxlePassage(this, towardsPrimary);
        else pendingAxles.add(() -> sensor.onAxlePassage(this, towardsPrimary));
    }

    /**
     * Obtains the driving adapter for the current circuit. The adapter is cached until a
     * subsequent manager read starts a new lifecycle.
     *
     * @return adapter backed by this manager's circuit
     */
    public TrainDrivingControl drivingControl() {
        if (drivingControl == null) drivingControl = new TrainDrivingControl(circuit());
        return drivingControl;
    }

    /**
     * Accesses the train's carriage-local circuit system, creating it on first use. For standalone simulations only, if stored
     * circuit data could not be read, the manager preserves it and returns a detached circuit.
     *
     * @return the train circuit facade, or the detached fallback
     */
    public cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem circuit() {
        var type = cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TYPE;
        if (this.unreadableTypes.contains(type)) {
            logFailure(
                    type,
                    "circuit",
                    new IllegalStateException("存档中的 TrainCircuitSystem 条目读档失败，已原样保留并降级为脱离控制副本"));
            if (fallbackCircuit == null)
                fallbackCircuit =
                        new cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem(
                                null);
            return fallbackCircuit;
        }
        return getOrCreateSystem(type);
    }

    /**
     * Accesses the train's acquisition and device bus system, creating it on first use. For standalone simulations only, if stored
     * acquisition data could not be read, the manager preserves it and returns an isolated system.
     *
     * @return the acquisition facade, or its isolated fallback
     */
    public cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem security() {
        var type = cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem.TYPE;
        if (this.unreadableTypes.contains(type)) {
            logFailure(
                    type,
                    "security",
                    new IllegalStateException("存档中的 TrainSecuritySystem 条目读档失败，已原样保留并降级为隔离空副本"));
            if (fallbackSecurity == null)
                fallbackSecurity =
                        new cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem(
                                null);
            return fallbackSecurity;
        }
        return getOrCreateSystem(type);
    }

    /**
     * Reconciles the consist, then runs train inputs, car scans and inputs, acquisition dispatch, car
     * and train monitors, and circuit resolution. All cars prepare actuation before any exchange; all
     * exchanges precede commits, followed by actuator feedback. Reentrant, client and repeated
     * completed tick calls are ignored.
     *
     * @param level current level, or null for detached evaluation
     * @param tick control tick shared by these phases
     */
    public void prepareControl(Level level, long tick) {
        if (preparedControlTick == tick
                || preparingControl
                || (level != null && level.isClientSide)) return;
        if (train != null) remapConsistIfNeeded();
        preparingControl = true;
        try {
            var circuitType =
                    cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TYPE;
            var securityType =
                    cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem.TYPE;
            var circuit = safeInvoke(circuitType, "circuit", this::circuit, null);
            var security = safeInvoke(securityType, "security", this::security, null);
            if (circuit != null && !this.unreadableTypes.contains(circuitType) && train != null)
                safeInvoke(circuitType, "observeSpeed", () -> circuit.observeSpeed(train.speed));
            for (var entry : List.copyOf(systems.entrySet()))
                safeInvoke(
                        entry.getKey(), "updateInputs", () -> entry.getValue().updateInputs(level));
            for (var cds : ordered) cds.beginCycle(tick);
            for (var cds : ordered) cds.inputs(level, tick);
            if (security != null && !this.unreadableTypes.contains(securityType))
                safeInvoke(securityType, "sample", () -> security.sample(tick));
            for (var cds : ordered) cds.monitors(level, tick);
            for (var entry : List.copyOf(systems.entrySet()))
                safeInvoke(
                        entry.getKey(),
                        "updateMonitors",
                        () -> entry.getValue().updateMonitors(level));
            if (circuit != null && !this.unreadableTypes.contains(circuitType))
                safeInvoke(circuitType, "resolve", circuit::resolve);
            for (var car : ordered) car.prepareActuation(tick);
            for (var car : ordered) car.exchange(tick);
            for (var car : ordered) car.actuate(tick);
            if (circuit != null && !unreadableTypes.contains(circuitType))
                safeInvoke(circuitType, "actuation", circuit::refreshActuators);
            preparedControlTick = tick;
        } finally {
            preparingControl = false;
        }
    }

    /**
     * Creates the registered context devices and records the available carriage-identity
     * baseline for this train.
     *
     * @param train owning Create train, or null for a detached manager
     */
    public TrainDeviceManager(Train train) {
        this.train = train;
        this.systems.putAll(TrainDeviceRegistry.createInitialContextDevices(this));
        resetConsistBaseline();
    }

    private boolean cachedCancelSlowdown = false;

    /**
     * Resolves an actor through its actual carriage entity rather than trusting a stale consist index.
     *
     * @param context actor movement context and local position
     * @return manager and current address, or null if no currently indexed physical carriage matches
     */
    public static Pair<TrainDeviceManager, TrainDeviceLocation> getManager(
            MovementContext context) {
        return context.contraption == null
                ? null
                : getManager(context.contraption.entity, context.localPos);
    }

    /**
     * Uses the entity's actual Create carriage and its owning train. The indexed manager must still
     * refer to that same physical object.
     *
     * @param contraption possibly moving carriage contraption
     * @param position carriage-local block position
     * @return manager and verified current address, or null when no active route matches
     */
    public static Pair<TrainDeviceManager, TrainDeviceLocation> getManager(
            AbstractContraptionEntity contraption, BlockPos position) {
        if (!(contraption instanceof CarriageContraptionEntity entity)) return null;
        var car = entity.getCarriage();
        if (car == null || car.train == null) return null;
        var owner = getManager(car.train);
        if (owner == null) return null;
        // The entity's trainId / carriageIndex can still be from the previous consist.
        UUID id = ((CarriageIdentity) car).lattice$carriageId();
        if (id == null) return null;
        var cds = owner.findCarriage(id);
        return cds == null || cds.carriage() != car ? null : Pair.of(owner, cds.location(position));
    }

    /**
     * Obtains the manager attached to a Create train through {@link TrainDeviceProvider}.
     *
     * @param train owning train
     * @return that train's device manager
     */
    public static TrainDeviceManager getManager(Train train) {
        return ((TrainDeviceProvider) train).lattice$getDeviceManager();
    }

    /**
     * Current systems keyed by registered type, iterated in insertion order. Use
     * {@link #getOrCreateSystem(TrainDeviceSystemType)} for registry validation, cache refresh
     * and sync initialization when adding a system.
     */
    protected final HashMap<TrainDeviceSystemType<?>, TrainDeviceSystem> systems =
            new LinkedHashMap<>();

    /** 认不出类型、类型当前未注册、或读档失败的存档条目：<b>原样保留</b>，下次写档原字节回写。 这类条目不会用默认实例、也不会用新数据覆盖。 */
    private final List<CompoundTag> preservedSystems = new ArrayList<>();
    private CompoundTag opaqueTable;

    // Only simulated trains own those records. An attached train derives both views from CDS.
    private boolean carriageView(TrainDeviceSystemType<?> type) {
        return train != null && (type == cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TYPE
                || type == cn.kycraft.lattice.create.content.train.security.TrainSecuritySystem.TYPE);
    }

    private static boolean readableTable(CompoundTag tag) {
        if (tag.contains(TAG_FORMAT)
                && (!tag.contains(TAG_FORMAT, Tag.TAG_INT) || tag.getInt(TAG_FORMAT) != CURRENT_FORMAT))
            return false;
        if (!tag.contains(TAG_SYSTEMS)) return !tag.contains(TAG_FORMAT);
        return tag.get(TAG_SYSTEMS) instanceof ListTag list
                && (list.isEmpty() || list.getElementType() == Tag.TAG_COMPOUND);
    }

    /** 读档失败（已原样保留）的类型：既不会补建默认实例，也不允许被新实例顶掉。 */
    private final Set<TrainDeviceSystemType<?>> unreadableTypes = new HashSet<>();

    /** 每个活设备最近一次完整序列化的条目，初始值来自读档。 */
    private final Map<TrainDeviceSystemType<?>, CompoundTag> lastSerialized = new LinkedHashMap<>();

    /** 上一次已知的编组（车厢 UUID 序列），用于下一 tick 开头的重映射。 */
    @Nullable private List<UUID> baselineCarriageIds;

    private boolean identitiesUnavailable;

    /** 编组变化信号（世界事件里只置位，动作推到下一 tick）。 */
    private boolean consistDirty = false;

    /** 异常日志限流器：同一设备同一回调的重复异常不会刷屏。 */
    private final DeviceFailureLog failureLog = new DeviceFailureLog(FAILURE_LOG_INTERVAL_MILLIS);

    // ------------------------------------------------------------------
    // 持久化
    // ------------------------------------------------------------------

    /**
     * Restores the registered systems from train NBT, reusing eligible existing instances
     * and filling missing context devices. Unknown entries and entries whose reader throws an
     * exception are kept as copies of their original NBT compounds for the next save. When
     * the system-list key is absent, only the configured context-device set is installed.
     * Older train-level circuit and acquisition rows fill missing physical slots by carriage
     * UUID. Unmatched, ambiguous and unreadable rows remain in the train save for recovery.
     * This also resets control adapters and refreshes the consist baseline and slowdown cache.
     *
     * @param tag train tag containing the saved device list
     */
    public void read(CompoundTag tag) {
        drivingControl = null;
        fallbackCircuit = null;
        fallbackSecurity = null;
        preparedControlTick = Long.MIN_VALUE;
        Map<TrainDeviceSystemType<?>, TrainDeviceSystem> existing =
                new LinkedHashMap<>(this.systems);
        List<CompoundTag> preserved = new ArrayList<>();
        this.systems.clear();
        this.preservedSystems.clear();
        this.unreadableTypes.clear();
        this.lastSerialized.clear();
        this.failureLog.clear();

        opaqueTable = null;
        if (!readableTable(tag)) {
            opaqueTable = new CompoundTag();
            for (var key : List.of(TAG_FORMAT, TAG_SYSTEMS))
                if (tag.contains(key)) opaqueTable.put(key, tag.get(key).copy());
            LOGGER.error("列车 {} 的设备表格式或容器无效，原表已保留", describeTrain());
        }
        if (opaqueTable != null || !tag.contains(TAG_SYSTEMS)) {
            // 升级前的存档，或列车 NBT 被其它模组重建过：没有设备数据，全部按上下文设备重建。
            for (TrainDeviceSystemType<?> type : TrainDeviceRegistry.CONTEXT) {
                this.systems.put(type, existing.computeIfAbsent(type, key -> key.create(this)));
            }

            resetConsistBaseline();
            updateCache();
            return;
        }

        ListTag systemList = tag.getList(TAG_SYSTEMS, Tag.TAG_COMPOUND);
        var seen = new HashSet<TrainDeviceSystemType<?>>();
        var duplicateViews = new HashSet<TrainDeviceSystemType<?>>();
        for (Tag item : systemList) {
            var id = ResourceLocation.tryParse(((CompoundTag) item).getString(TAG_SYSTEM_TYPE));
            var type = id == null ? null : TrainDeviceRegistry.get(id);
            if (type == null || seen.add(type)) continue;
            if (carriageView(type)) duplicateViews.add(type);
            else if (unreadableTypes.add(type))
                LOGGER.error("列车 {} 的设备表重复声明 {}，保留全部原始条目", describeTrain(), id);
        }
        for (int i = 0; i < systemList.size(); i++) {
            CompoundTag systemTag = systemList.getCompound(i);
            // 先留一份原始字节：迁移/读取可能就地改 tag，回写兜底用的必须是磁盘上的原样。
            CompoundTag raw = systemTag.copy();
            String typeString = systemTag.getString(TAG_SYSTEM_TYPE);
            ResourceLocation typeId = ResourceLocation.tryParse(typeString);
            if (typeId == null) {
                LOGGER.error("列车 {} 的设备条目缺少合法 Type（{}），原始 NBT 已原样保留", describeTrain(), typeString);
                preserved.add(raw);
                continue;
            }
            TrainDeviceSystemType<?> type = TrainDeviceRegistry.get(typeId);
            if (type == null) {
                LOGGER.warn("列车 {} 引用了未知或未注册的设备类型 {}，原始 NBT 已原样保留", describeTrain(), typeId);
                preserved.add(raw);
                continue;
            }
            if (carriageView(type)) {
                if (duplicateViews.contains(type) || LegacyCarriageSystems.retainAfterRestore(train, type, raw))
                    preserved.add(raw);
                continue;
            }
            if (unreadableTypes.contains(type)) {
                preserved.add(raw);
                continue;
            }
            TrainDeviceSystem system = existing.get(type);
            try {
                if (system == null) system = type.create(this);
                system.read(systemTag.copy());
            } catch (Exception e) {
                // 不重置为默认实例（那等于把这条原始数据删掉），原样保留并跳过补建。
                LOGGER.error("设备 {} 在列车 {} 上读档失败，该条目已原样保留（不补默认值、不覆盖）", typeId, describeTrain(), e);
                preserved.add(raw);
                this.unreadableTypes.add(type);
                continue;
            }
            this.systems.put(type, system);
            this.lastSerialized.put(type, raw);
        }

        // 存档里缺的上下文设备自动补建（老版本 read() 会把它们清掉）；读档失败的类型不补建。
        for (TrainDeviceSystemType<?> type : TrainDeviceRegistry.CONTEXT) {
            if (this.systems.containsKey(type) || this.unreadableTypes.contains(type)) {
                continue;
            }
            TrainDeviceSystem system = existing.get(type);
            this.systems.put(type, system != null ? system : type.create(this));
            LOGGER.info(
                    "列车 {} 的存档缺少上下文设备 {}，已补建", describeTrain(), TrainDeviceRegistry.getKey(type));
        }

        this.preservedSystems.clear();
        this.preservedSystems.addAll(preserved);
        resetConsistBaseline();
        updateCache();
    }

    /**
     * 写档。<b>绝不静默丢条目</b>：
     *
     * <ul>
     * <li>读不懂 / 未注册的历史条目原样回写；
     * <li>设备写失败时沿用最近的完整条目；首次写失败只跳过该设备，本实例下次保存会重试；
     * <li>绕过注册校验放入的设备同样隔离，并记录错误，以免影响其他设备。
     * </ul>
     * <p>Writes registered train systems and previously preserved entries. On an attached train the
     * live circuit and acquisition facades are skipped: physical carriage stores own their state. A
     * failed write uses the last complete entry if one exists.
     *
     * @param tag destination train NBT
     */
    public void write(CompoundTag tag) {
        if (opaqueTable != null) {
            for (var key : List.of(TAG_FORMAT, TAG_SYSTEMS)) {
                if (opaqueTable.contains(key)) tag.put(key, opaqueTable.get(key).copy());
                else tag.remove(key);
            }
            return;
        }
        ListTag systemList = new ListTag();
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystemType<?> type = entry.getKey();
            if (carriageView(type)) continue;
            ResourceLocation id = TrainDeviceRegistry.getKey(type);
            if (id == null || TrainDeviceRegistry.get(id) != type) {
                LOGGER.error("列车 {} 的设备 {} 已失去注册绑定，跳过本次序列化", describeTrain(), type);
                CompoundTag previous = lastSerialized.get(type);
                if (previous != null) systemList.add(previous.copy());
                continue;
            }
            CompoundTag systemTag = new CompoundTag();
            systemTag.putString(TAG_SYSTEM_TYPE, id.toString());
            try {
                entry.getValue().write(systemTag);
            } catch (Exception e) {
                CompoundTag previous = lastSerialized.get(type);
                if (previous == null) {
                    LOGGER.error("列车 {} 的新设备 {} 首次序列化失败，本轮跳过，下次保存重试", describeTrain(), id, e);
                } else {
                    LOGGER.error("列车 {} 的设备 {} 序列化失败，沿用上次完整条目", describeTrain(), id, e);
                    systemList.add(previous.copy());
                }
                continue;
            }
            if (this.unreadableTypes.contains(type)) {
                LOGGER.error("设备 {} 在列车 {} 上同时存在读档失败的原条目与新实例，两份都会保留", id, describeTrain());
            }
            lastSerialized.put(type, systemTag.copy());
            systemList.add(systemTag);
        }
        for (CompoundTag preserved : this.preservedSystems) {
            systemList.add(preserved.copy());
        }
        tag.putInt(TAG_FORMAT, CURRENT_FORMAT);
        tag.put(TAG_SYSTEMS, systemList);
    }

    // ------------------------------------------------------------------
    // tick / 信号等回调：全部经 safeInvoke，异常不外抛
    // ------------------------------------------------------------------

    /**
     * Ticks indexed carriages first on a non-client level, then dispatches the train-system hooks in
     * the current map order. Each physical manager suppresses duplicate regular ticks for its last
     * game time.
     *
     * @param level level supplied to the update
     */
    public void tick(Level level) {
        if (level != null && !level.isClientSide) for (var cds : carriages()) cds.tick(level);
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(entry.getKey(), "tick", () -> system.tick(level));
        }
    }

    /**
     * Returns the first device speed override in manager iteration order. Active circuit
     * control takes precedence over these callbacks; an exception in an individual callback
     * is treated as no override.
     *
     * @return Create train speed in blocks per tick, or empty to keep the existing speed
     */
    public Optional<Double> beforeSpeed() {
        var circuit =
                getSystem(cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.TYPE);
        if (circuit != null && circuit.resolution().controlled()) return Optional.empty();
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            Optional<Double> newSpeed =
                    safeInvoke(
                            entry.getKey(), "beforeSpeed", system::beforeSpeed, Optional.empty());
            if (newSpeed.isPresent()) return newSpeed;
        }
        return Optional.empty();
    }

    /**
     * Forwards the current train speed to each device as supplied by Create.
     *
     * @param speed signed Create speed in blocks per tick
     */
    public void notifySpeed(double speed) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(entry.getKey(), "notifySpeed", () -> system.notifySpeed(speed));
        }
    }

    /**
     * Offers a front traversal observation to devices and stops at the first one that
     * handles it. Otherwise the Create signal listener can process the observation.
     *
     * @param distance traversal distance supplied by the front listener
     * @param pair encountered edge point and its track-node pair
     * @return true when a device handled the observation
     */
    public boolean notifySignalFront(
            Double distance, Pair<TrackEdgePoint, Couple<TrackNode>> pair) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            // 抛异常时视为「不拦截」，交回 Create 原本的信号 listener。
            if (safeInvoke(
                    entry.getKey(),
                    "notifySignalFront",
                    () -> system.notifySignalFront(distance, pair),
                    false)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Offers a rear traversal observation to devices and stops at the first one that
     * handles it. The return value is the manager's handled flag, rather than the return value
     * of Create's rear listener.
     *
     * @param distance traversal distance supplied by the rear listener
     * @param pair encountered edge point and its track-node pair
     * @return true when a device handled the observation
     */
    public boolean notifySignalBack(Double distance, Pair<TrackEdgePoint, Couple<TrackNode>> pair) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            if (safeInvoke(
                    entry.getKey(),
                    "notifySignalBack",
                    () -> system.notifySignalBack(distance, pair),
                    false)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // 设备查询 / 创建
    // ------------------------------------------------------------------

    /**
     * Looks up the currently attached instance without creating a device.
     *
     * @param type device type, or null
     * @param <T> device system type
     * @return attached instance, or null when absent
     */
    @SuppressWarnings("unchecked")
    @Nullable
    public <T extends TrainDeviceSystem> T getSystem(TrainDeviceSystemType<T> type) {
        if (type == null) {
            return null;
        }
        TrainDeviceSystem system = this.systems.get(type);
        return system == null ? null : (T) system;
    }

    /**
     * Returns the existing system or creates one for a registered type. A newly created
     * sync-enabled system is marked dirty and the cached slowdown decision is refreshed.
     *
     * @param type device type whose instance is required
     * @param <T> device system type
     * @return the attached system
     * @throws NullPointerException if the type is null
     * @throws IllegalStateException if creation would use an unregistered or mismatched type,
     *         or replace a preserved unreadable entry
     */
    @SuppressWarnings("unchecked")
    public <T extends TrainDeviceSystem> T getOrCreateSystem(TrainDeviceSystemType<T> type) {
        Objects.requireNonNull(type, "type");
        TrainDeviceSystem existing = this.systems.get(type);
        if (existing != null) {
            return (T) existing;
        }
        ResourceLocation id = TrainDeviceRegistry.getKey(type);
        if (id == null || TrainDeviceRegistry.get(id) != type) {
            throw new IllegalStateException(
                    "设备类型未注册：" + type + "（列车 " + describeTrain() + "），调用点：" + describeCaller());
        }
        if (this.unreadableTypes.contains(type)) {
            // 该类型在存档里有一条读不懂的原始条目还等着回写：绝不能用新实例顶掉它。
            throw new IllegalStateException(
                    "设备类型 "
                            + id
                            + "（列车 "
                            + describeTrain()
                            + "）的存档条目读档失败、已原样保留，拒绝用新实例覆盖；原始数据会原字节回写");
        }
        T system = type.create(this);
        this.systems.put(type, system);
        if (system.isSyncEnabled()) {
            // 玩家可能已经订阅了这列车：新设备要补一次 FULL。
            markSyncDirty(system);
        }
        updateCache();
        return system;
    }

    /**
     * Reads the most recently computed slowdown decision without invoking any devices.
     *
     * @return whether a device requested cancellation on the last cache update
     */
    public boolean cancelSlowdown() {
        return cachedCancelSlowdown;
    }

    /**
     * Recomputes the slowdown decision by OR-ing the current devices' requests.
     * A device callback exception contributes false for that device.
     */
    public void updateCache() {
        cachedCancelSlowdown = false;
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            cachedCancelSlowdown |=
                    safeInvoke(entry.getKey(), "cancelSlowdown", system::cancelSlowdown, false);
        }
    }

    /**
     * Forwards the distance from the current Create navigation update to each system.
     *
     * @param distance navigation update's distance, in blocks
     */
    public void notifyDistance(double distance) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(entry.getKey(), "notifyDistance", () -> system.notifyDistance(distance));
        }
    }

    /**
     * Returns the owning train.
     *
     * @return Create train supplied at construction, or null for a detached manager
     */
    public Train getTrain() {
        return train;
    }

    /**
     * Notifies indexed physical carriage systems before train-level systems. The native Create
     * disassembly path calls this after successful disassembly; suspending a carrier is different.
     *
     * @param assemblyDirection assembly direction supplied by the caller
     * @param pos disassembly position supplied by the caller
     */
    public void notifyDisassemble(Direction assemblyDirection, BlockPos pos) {
        for (var cds : carriages()) cds.disassemble(assemblyDirection, pos);
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(
                    entry.getKey(),
                    "notifyDisassemble",
                    () -> system.notifyDisassemble(assemblyDirection, pos));
        }
    }

    /** Notifies the attached devices after Create collects initially occupied signal blocks. */
    public void notifySignalCollection() {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(entry.getKey(), "notifySignalCollection", system::notifySignalCollection);
        }
    }

    /**
     * Reconciles the consist on a non-null server level and then invokes the early-tick
     * callback on attached systems.
     *
     * @param level level for the early update, or null for a detached callback pass
     */
    public void earlyTick(Level level) {
        // 编组重映射只在下一次 tick 开头生效，绝不在 setTrain / read 等世界事件里改状态。
        if (level != null && !level.isClientSide) {
            remapConsistIfNeeded();
        }
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(entry.getKey(), "earlyTick", () -> system.earlyTick(level));
        }
    }

    /**
     * Forwards a custom track-segment update to the current devices.
     *
     * @param segmentType namespaced identifier of the updated segment type
     */
    public void onSegmentUpdated(ResourceLocation segmentType) {
        for (Map.Entry<TrainDeviceSystemType<?>, TrainDeviceSystem> entry :
                this.systems.entrySet()) {
            TrainDeviceSystem system = entry.getValue();
            safeInvoke(
                    entry.getKey(), "onSegmentUpdated", () -> system.onSegmentUpdated(segmentType));
        }
    }

    // ------------------------------------------------------------------
    // 状态同步（I-02）
    // ------------------------------------------------------------------

    /**
     * Marks a typed, sync-enabled system for later synchronization. The mark does not send
     * a packet immediately.
     *
     * @param system system whose published state changed; null is ignored
     */
    public void markSyncDirty(TrainDeviceSystem system) {
        if (system == null || !system.isSyncEnabled()) {
            return;
        }
        TrainDeviceSystemType<?> type = system.getType();
        if (type == null) {
            return;
        }
        TrainDeviceSyncManager.get().markDirty(this, TrainDeviceRegistry.getKey(type));
    }

    /**
     * Checks the live systems for one that opts into device synchronization.
     *
     * @return whether at least one current system enables synchronization
     */
    public boolean hasSyncSystems() {
        for (TrainDeviceSystem system : this.systems.values()) {
            if (system.isSyncEnabled()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Exposes the current system table for read-only iteration; later attachments and
     * reloads are visible through the same view.
     *
     * @return unmodifiable live map of device types to their attached instances
     */
    public Map<TrainDeviceSystemType<?>, TrainDeviceSystem> systemsView() {
        return Collections.unmodifiableMap(this.systems);
    }

    // ------------------------------------------------------------------
    // 编组变化（I-05）
    // ------------------------------------------------------------------

    /**
     * Marks the consist for reindexing and invalidates the last prepared control tick. The next
     * operation that reconciles the consist observes the change.
     */
    public void markConsistDirty() {
        this.consistDirty = true;
        preparedControlTick = Long.MIN_VALUE;
    }

    /**
     * Returns the most recent reliable ordered carriage identities captured by this
     * manager.
     *
     * @return immutable baseline in carriage order, or an empty list when none is available
     */
    public List<UUID> getBaselineCarriageIds() {
        return baselineCarriageIds == null ? List.of() : baselineCarriageIds;
    }

    /**
     * Reads the outstanding change-notification flag. Reading it does not compare
     * the train's current carriage list to its baseline.
     *
     * @return whether {@link #markConsistDirty()} has marked the consist since reconciliation or reset
     */
    public boolean isConsistDirty() {
        return consistDirty;
    }

    /**
     * Reconciles the physical carriage index without guessing missing or duplicate UUIDs. Foreign
     * trains cannot reclaim moved cars: their obsolete index is released. Reliable identity changes
     * are sent to train-system observers with a mapping when a previous baseline exists.
     */
    public void remapConsistIfNeeded() {
        if (train == null) {
            return;
        }
        // A merged-away Train can still hold its former carriages until Create discards it.
        // It must never reclaim their live CDS or issue another command to them.
        for (var car : train.carriages) {
            if (car.train != null && car.train != train) {
                for (var previous : ordered) previous.unbind(this);
                byCarriage = Map.of();
                ordered = List.of();
                consistDirty = false;
                return;
            }
        }
        var ids = TrainAssemblies.carriageIds(train);
        consistDirty = false;
        if (describeIdentityProblem(ids) == null) {
            indexCarriages(ids);
        } else if (!ordered.isEmpty() || !byCarriage.isEmpty()) {
            for (var previous : ordered) previous.unbind(this);
            byCarriage = Map.of();
            ordered = List.of();
            consistDirty = false;
            preparedControlTick = Long.MIN_VALUE;
        }
        observeConsist(train.id, ids);
    }

    void observeConsist(UUID trainId, List<UUID> current) {
        consistDirty = false;
        if (!identitiesUnavailable && current.equals(baselineCarriageIds)) {
            return;
        }
        String problem = describeIdentityProblem(current);
        TrainAssemblyChanged change = null;
        if (problem != null) {
            if (identitiesUnavailable) {
                return;
            }
            identitiesUnavailable = true;
            LOGGER.warn("列车 {} 的编组身份不可用：{}", trainId, problem);
        } else {
            if (baselineCarriageIds != null && !baselineCarriageIds.equals(current)) {
                change = TrainAssemblyChanged.of(trainId, baselineCarriageIds, current);
            }
            identitiesUnavailable = false;
            baselineCarriageIds = List.copyOf(current);
        }
        TrainAssemblyChanged mapping = change;
        for (var entry : systems.entrySet()) {
            safeInvoke(
                    entry.getKey(),
                    "onConsistObserved",
                    () -> entry.getValue().onConsistObserved(problem == null, mapping));
        }
    }

    @Nullable
    private static String describeIdentityProblem(List<UUID> ids) {
        Set<UUID> seen = new HashSet<>();
        for (int i = 0; i < ids.size(); i++) {
            UUID id = ids.get(i);
            if (id == null) {
                return "编组第 " + i + " 节车厢没有 LatticeCarriageId";
            }
            if (!seen.add(id)) {
                return "编组第 " + i + " 节车厢的 id 与前面重复（" + id + "）";
            }
        }
        return null;
    }

    private void resetConsistBaseline() {
        List<UUID> ids = TrainAssemblies.carriageIds(train);
        baselineCarriageIds =
                train != null && describeIdentityProblem(ids) == null ? List.copyOf(ids) : null;
        identitiesUnavailable = false;
        this.consistDirty = false;
    }

    // ------------------------------------------------------------------
    // 异常隔离
    // ------------------------------------------------------------------

    private void safeInvoke(TrainDeviceSystemType<?> type, String callback, Runnable body) {
        try {
            body.run();
        } catch (Exception e) {
            logFailure(type, callback, e);
        }
    }

    private <T> T safeInvoke(
            TrainDeviceSystemType<?> type,
            String callback,
            java.util.function.Supplier<T> body,
            T fallback) {
        try {
            return body.get();
        } catch (Exception e) {
            logFailure(type, callback, e);
            return fallback;
        }
    }

    /**
     * 记录设备回调异常：首次带完整栈；同一设备同一回调在 {@link #FAILURE_LOG_INTERVAL_MILLIS} 窗口内只记 debug，窗口外的下一条再记
     * warn。设备本身不计数、不停用。
     */
    private void logFailure(
            @Nullable TrainDeviceSystemType<?> type, String callback, Exception error) {
        String typeId = describeTypeId(type);
        if (!failureLog.shouldLog(typeId + '#' + callback, System.currentTimeMillis())) {
            LOGGER.debug(
                    "设备 {} 的回调 {} 在列车 {} 上再次抛出异常（{} 秒内已记录过）：{}",
                    typeId,
                    callback,
                    describeTrain(),
                    FAILURE_LOG_INTERVAL_MILLIS / 1000,
                    error.toString());
            return;
        }
        LOGGER.warn(
                "设备 {} 的回调 {} 在列车 {} 上抛出异常，已捕获并跳过本次调用：{}",
                typeId,
                callback,
                describeTrain(),
                error.toString(),
                error);
    }

    private static String describeTypeId(@Nullable TrainDeviceSystemType<?> type) {
        if (type == null) {
            return "<unknown>";
        }
        ResourceLocation id = TrainDeviceRegistry.getKey(type);
        return id == null ? type.getClass().getName() : id.toString();
    }

    private String describeTrain() {
        return train == null ? "<detached>" : String.valueOf(train.id);
    }

    private static String describeCaller() {
        return StackWalker.getInstance()
                .walk(
                        frames ->
                                frames.skip(2)
                                        .findFirst()
                                        .map(
                                                frame ->
                                                        frame.getClassName()
                                                                + "#"
                                                                + frame.getMethodName()
                                                                + ":"
                                                                + frame.getLineNumber())
                                        .orElse("<unknown>"));
    }
}

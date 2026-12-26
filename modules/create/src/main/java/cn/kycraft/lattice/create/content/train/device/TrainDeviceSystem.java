package cn.kycraft.lattice.create.content.train.device;

import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;

import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.structure.Pair;

import net.createmod.catnip.data.Couple;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

import java.util.Optional;

import javax.annotation.Nullable;

/**
 * A train-level device that can observe movement, handle signal points and save its own state.
 * A manager dispatches these hooks to its attached systems. To obtain an instance of a registered
 * type through a manager, use {@link TrainDeviceManager#getOrCreateSystem(TrainDeviceSystemType)}.
 */
public class TrainDeviceSystem {

    /** 设备状态当前的存档 schema 版本。设备覆写 {@link #schemaVersion()} 表示自己升到了更高版本。 */
    public static final int CURRENT_SCHEMA_VERSION = 1;

    /** 没有 {@code SchemaVersion} 键的旧档按 0 处理。 */
    public static final int LEGACY_SCHEMA_VERSION = 0;

    /**
     * Key for the device schema version written by {@link #write(CompoundTag)}. An absent key means
     * {@link #LEGACY_SCHEMA_VERSION}, independently of where the device payload is stored.
     */
    protected static final String TAG_SCHEMA_VERSION = "SchemaVersion";
    /**
     * Key for the device payload compound. If the entry has no compound at this key,
     * {@link #read(CompoundTag)} reads device fields from the entry itself.
     */
    protected static final String TAG_DATA = "Data";

    /** The manager supplied at construction, or {@code null} for a device constructed without one. */
    protected final TrainDeviceManager manager;
    private boolean initialized = false;
    private TrainDeviceSystemType<?> type;

    /**
     * Stores the manager reference without registering the device or assigning its type.
     * {@link TrainDeviceSystemType#create(TrainDeviceManager)} binds the type after its factory returns.
     *
     * @param manager manager to retain, or {@code null} for a detached device
     */
    public TrainDeviceSystem(TrainDeviceManager manager) {
        this.manager = manager;
    }

    /**
     * 由 {@link TrainDeviceSystemType#create(TrainDeviceManager)} 回填，用于日志与迁移表查找。
     *
     * @return 此实例绑定的类型；尚未绑定时为 {@code null}
     */
    @Nullable
    public TrainDeviceSystemType<?> getType() {
        return type;
    }

    void attachType(@Nullable TrainDeviceSystemType<?> type) {
        if (this.type != null && this.type != type) {
            throw new IllegalStateException(
                    "TrainDeviceSystem 已被绑定到 " + this.type + "，不能重新绑定到 " + type);
        }
        this.type = type;
    }

    /**
     * 当前设备状态的 schema 版本。字段改名/增删时提升它，并在 {@link TrainDeviceSystemType#addMigration(int,
     * java.util.function.Consumer)} 里登记迁移。
     *
     * @return 本设备可读取并写入存档的当前版本号
     */
    public int schemaVersion() {
        return CURRENT_SCHEMA_VERSION;
    }

    /**
     * 写档。默认把设备字段放进 {@code Data} 子 tag，并写入 {@code SchemaVersion}，因此即使设备什么都不存， 存档里也会留下版本号，为将来的迁移留下依据。
     *
     * @param systemTag 保存版本号和新设备数据子标签的目标条目
     */
    public void write(CompoundTag systemTag) {
        systemTag.putInt(TAG_SCHEMA_VERSION, schemaVersion());
        CompoundTag data = new CompoundTag();
        writeData(data);
        systemTag.put(TAG_DATA, data);
    }

    /**
     * Reads the device payload. A compound under {@link #TAG_DATA} holds the fields; otherwise the
     * outer tag itself holds them. Independently, the saved version is read from {@link #TAG_SCHEMA_VERSION}
     * or defaults to {@link #LEGACY_SCHEMA_VERSION} when absent. A bound type migrates the selected
     * compound in place before {@link #readData(CompoundTag, int)} receives it and the original version.
     *
     * @param systemTag saved device entry, either wrapped or flat
     * @throws IllegalStateException if the saved schema version is newer than this device supports
     */
    public void read(CompoundTag systemTag) {
        int version =
                systemTag.contains(TAG_SCHEMA_VERSION)
                        ? systemTag.getInt(TAG_SCHEMA_VERSION)
                        : LEGACY_SCHEMA_VERSION;
        CompoundTag data =
                systemTag.contains(TAG_DATA, Tag.TAG_COMPOUND)
                        ? systemTag.getCompound(TAG_DATA)
                        : systemTag;
        if (version > schemaVersion()) {
            // 高版本存档里有本实现不认识的字段：读下去再写回就是静默改数据，宁可让这一条读档失败，
            // 由 TrainDeviceManager 把原始条目原样保留。
            throw new IllegalStateException(
                    "设备 "
                            + describeType()
                            + " 的存档 schema 版本 "
                            + version
                            + " 高于当前实现 "
                            + schemaVersion()
                            + "，拒绝按低版本读取（原始条目会原样保留）");
        }
        if (type != null) {
            type.migrate(data, version);
        }
        readData(data, version);
    }

    /**
     * 设备状态的写入覆盖点。{@code data} 是 {@code Data} 子 tag（旧档迁移后同样指向设备数据）。
     *
     * @param data 本次写档新建的设备数据子标签
     */
    protected void writeData(CompoundTag data) {}

    /**
     * 设备状态的读取覆盖点。{@code version} 是迁移前的存档版本；缺少版本键时为 0。
     *
     * @param data 所选设备数据，已经过所属类型登记的迁移
     * @param version 原存档中的版本；缺少版本键时为 0
     */
    protected void readData(CompoundTag data, int version) {}

    /**
     * Runs this device's regular update. The base implementation calls {@link #initializeServer(Level)}
     * on the first non-client tick that completes initialization; a failed attempt can be retried on
     * a later tick. Overrides that need this initialization must call {@code super.tick(level)}.
     *
     * @param level level in which the train is being updated
     */
    public void tick(Level level) {
        if (!initialized && !level.isClientSide) {
            initializeServer(level);
            initialized = true;
        }
    }

    /**
     * Phase 1: update only this device's cab/acquisition inputs.
     *
     * @param level level supplied for this acquisition phase, or {@code null} for detached evaluation
     */
    public void updateInputs(Level level) {}

    /**
     * Phase 2: monitoring hosts consume sampled inputs and drive only their own TCS ports.
     *
     * @param level level supplied for this monitoring phase, or {@code null} for detached evaluation
     */
    public void updateMonitors(Level level) {}

    /**
     * Offers a replacement for the train's speed. The manager skips this query under active circuit
     * control; otherwise it takes the first present value in its current device order.
     *
     * @return the proposed speed, or an empty optional to defer to the next device (the default)
     */
    public Optional<Double> beforeSpeed() {
        return Optional.empty();
    }

    /**
     * Observes the train speed reported by the manager. Unlike {@link #beforeSpeed()}, this notification
     * does not choose a replacement. The default implementation does nothing.
     *
     * @param speed train speed supplied by the caller
     */
    public void notifySpeed(double speed) {}

    /**
     * Handles a rear traversal point before Create's original rear signal listener runs.
     * When a device handles the point, the rear listener wrapper returns {@code false} without
     * calling the original listener.
     *
     * @param distance traversal distance supplied by the rear listener
     * @param pair encountered edge point and its pair of track nodes
     * @return {@code true} to handle the point and stop querying devices; {@code false} to defer (the default)
     */
    public boolean notifySignalBack(Double distance, Pair<TrackEdgePoint, Couple<TrackNode>> pair) {
        return false;
    }

    /**
     * Handles a front traversal point before Create's original front signal listener runs.
     * When a device handles the point, the front listener wrapper returns {@code true} without
     * calling the original listener.
     *
     * @param distance traversal distance supplied by the front listener
     * @param pair encountered edge point and its pair of track nodes
     * @return {@code true} to handle the point and stop querying devices; {@code false} to defer (the default)
     */
    public boolean notifySignalFront(
            Double distance, Pair<TrackEdgePoint, Couple<TrackNode>> pair) {
        return false;
    }

    /**
     * Requests suppression of Create's passive slowdown when its fallback path consults devices.
     * The manager caches the OR of these requests when {@link TrainDeviceManager#updateCache()} runs;
     * reading its decision does not call this hook again.
     *
     * @return {@code true} to request cancellation; {@code false} to make no request (the default)
     */
    public boolean cancelSlowdown() {
        return false;
    }

    /**
     * Observes the distance passed to the train's navigation update. On the native Create path, the
     * manager notifies devices after {@link #notifySpeed(double)}. The default implementation does nothing.
     *
     * @param distance movement distance supplied by the caller, not a cumulative odometer reading
     */
    public void notifyDistance(double distance) {}

    /**
     * Initializes this instance on the server. The inherited {@link #tick(Level)} marks initialization
     * complete only after this hook returns normally. The default implementation does nothing.
     *
     * @param level non-client level supplied by the base tick
     */
    public void initializeServer(Level level) {}

    /**
     * Receives a train disassembly notification. Create supplies its assembly direction and position
     * after successful disassembly; other callers can supply their own values. The default does nothing.
     *
     * @param assemblyDirection assembly direction supplied by the caller
     * @param pos disassembly position supplied by the caller
     */
    public void notifyDisassemble(Direction assemblyDirection, BlockPos pos) {}

    /**
     * Returns the original manager reference; it is not looked up again when the device is queried.
     *
     * @return the manager passed to the constructor, or {@code null} if none was supplied
     */
    public TrainDeviceManager getManager() {
        return manager;
    }

    /**
     * Observes completion of Create's initial occupied-signal-block collection for this train.
     * This notification is not a per-point signal interception. The default implementation does nothing.
     */
    public void notifySignalCollection() {}

    /**
     * Receives the manager's early update. On the native Create path this runs as Create's early tick
     * returns; on a server level the manager first checks for a consist remap. The default does nothing.
     *
     * @param level level supplied by the manager
     */
    public void earlyTick(Level level) {}

    /**
     * Observes a track-segment update by type. The track propagator can notify once for each matching
     * travelling point, so multiple notifications can name the same type. The default does nothing.
     *
     * @param segmentType identifier of the updated segment type, not an individual track edge
     */
    public void onSegmentUpdated(ResourceLocation segmentType) {}

    // ------------------------------------------------------------------
    // 状态同步（I-02）：默认不参与同步，通道对默认设备零开销
    // ------------------------------------------------------------------

    /**
     * 是否把状态同步到客户端。默认 {@code false}：同步管理器不会序列化、订阅、发包， 这条路径对不声明同步的设备完全不产生开销。
     *
     * @return 此设备是否声明同步状态给客户端
     */
    public boolean isSyncEnabled() {
        return false;
    }

    /**
     * 只写要同步给客户端的字段（白名单）。服务端在状态变化后调用。
     *
     * @param tag 接收同步字段的目标标签
     */
    public void writeSyncTag(CompoundTag tag) {}

    /**
     * 客户端解析同步状态；{@code version} 是服务端快照里的 schema 版本。
     *
     * @param tag 要读取的同步数据
     * @param version 服务器快照中的 schema 版本
     */
    public void readSyncTag(CompoundTag tag, int version) {}

    /** 状态变化后调用（服务端）。不声明同步的设备调用它是无操作。 */
    protected final void markSyncDirty() {
        if (manager != null) {
            manager.markSyncDirty(this);
        }
    }

    // ------------------------------------------------------------------
    // 编组变化（I-05）
    // ------------------------------------------------------------------

    /**
     * 列车编组发生变化时回调（已在服务端 tick 开头统一重映射之后）。默认无操作； 设备可以按 {@link TrainAssemblyChanged#oldToNewIndex()}
     * 重写自己按 {@link TrainDeviceLocation} 索引的状态表，按 {@code movedOut/movedIn} 决定设备归属。
     *
     * @param change 两个已知编组间的车厢索引映射
     */
    public void onConsistChanged(TrainAssemblyChanged change) {}

    /**
     * Called on a consist change, identity loss or recovery. Geometry-derived devices can rescan
     * the train here. A mapping exists only between two known, distinct consists.
     *
     * @param identitiesReliable whether the current carriage identities can be used for remapping
     * @param mapping old-to-new mapping when two known, distinct consists can be compared; otherwise null
     */
    public void onConsistObserved(
            boolean identitiesReliable, @Nullable TrainAssemblyChanged mapping) {
        if (mapping != null) {
            onConsistChanged(mapping);
        }
    }

    private String describeType() {
        TrainDeviceSystemType<?> current = type;
        if (current == null) {
            return getClass().getName();
        }
        ResourceLocation id = current.id();
        return id == null ? getClass().getName() : id.toString();
    }
}

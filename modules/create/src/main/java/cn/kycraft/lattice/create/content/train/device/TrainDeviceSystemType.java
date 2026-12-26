package cn.kycraft.lattice.create.content.train.device;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Describes a train device's factory and the migrations for its saved data. A descriptor may
 * have an ID without being registered; {@link TrainDeviceRegistry#register(ResourceLocation,
 * TrainDeviceSystemType, boolean)} registers it for lookup by managers.
 *
 * @param <T> train device produced by this descriptor
 */
public class TrainDeviceSystemType<T extends TrainDeviceSystem> {

    private final Function<TrainDeviceManager, T> factory;
    private final TreeMap<Integer, Consumer<CompoundTag>> migrations = new TreeMap<>();
    private ResourceLocation id;

    /**
     * Retains the factory without calling it, assigning an ID or registering this descriptor.
     *
     * @param factory function called with the manager supplied to {@link #create(TrainDeviceManager)}
     * @throws NullPointerException if the factory is null
     */
    public TrainDeviceSystemType(Function<TrainDeviceManager, T> factory) {
        this.factory = Objects.requireNonNull(factory, "factory");
    }

    /**
     * Builds a descriptor with no assigned ID. Its factory is not run until a device is requested.
     *
     * @param <T> device type produced by the factory
     * @param factory function to call with the requesting manager
     * @return a new, unregistered descriptor holding the factory
     * @throws NullPointerException if the factory is null
     */
    public static <T extends TrainDeviceSystem> TrainDeviceSystemType<T> of(
            Function<TrainDeviceManager, T> factory
    ) {
        return new TrainDeviceSystemType<>(factory);
    }

    /**
     * 带稳定 id 的写法。id 与 {@link TrainDeviceRegistry#register(ResourceLocation, TrainDeviceSystemType, boolean)}
     * 传入的一致即可（重复绑定到同一个 id 是幂等的）。
     *
     * @param <T> 工厂所产生的列车设备类型
     * @param id 要绑定的 ID；为 {@code null} 时不绑定
     * @param factory 按给定 manager 提供设备的工厂
     * @return 持有该工厂的新类型，尚未注册
     */
    public static <T extends TrainDeviceSystem> TrainDeviceSystemType<T> of(
            ResourceLocation id,
            Function<TrainDeviceManager, T> factory
    ) {
        TrainDeviceSystemType<T> type = new TrainDeviceSystemType<>(factory);
        type.assignId(id);
        return type;
    }

    /**
     * Calls the factory with the supplied manager and binds this descriptor to a non-null result.
     * This method does not cache the result or replace its constructor-supplied manager. A factory
     * may return an instance already bound to this descriptor.
     *
     * @param trainDeviceManager manager passed unchanged to the factory
     * @return the factory result, including {@code null} if the factory returns it
     * @throws IllegalStateException if the result is already bound to a different descriptor
     */
    public T create(TrainDeviceManager trainDeviceManager) {
        T system = factory.apply(trainDeviceManager);
        if (system != null) {
            system.attachType(this);
        }
        return system;
    }

    /**
     * 稳定 id；未注册且未显式指定时为 {@code null}。
     *
     * @return 已绑定的标识，未绑定时为 {@code null}
     */
    @Nullable
    public ResourceLocation id() {
        return id;
    }

    void assignId(@Nullable ResourceLocation id) {
        if (id == null) {
            return;
        }
        if (this.id != null && !this.id.equals(id)) {
            throw new IllegalStateException("TrainDeviceSystemType 已绑定到 " + this.id + "，不能再绑定到 " + id);
        }
        this.id = id;
    }

    /**
     * 登记一条迁移：从 {@code fromVersion} 版本的存档迁移到下一个版本。迁移按版本升序执行，
     * 旧档（版本 0）会依次跑完所有登记的迁移。
     *
     * @param fromVersion 本步迁移所接收的原始版本号
     * @param migration 原地修改设备数据的迁移步骤
     * @return 此描述符，可继续登记迁移
     */
    public TrainDeviceSystemType<T> addMigration(int fromVersion, Consumer<CompoundTag> migration) {
        Objects.requireNonNull(migration, "migration");
        migrations.put(fromVersion, migration);
        return this;
    }

    /**
     * 对设备数据就地执行从 {@code version} 开始的所有迁移。
     *
     * @param data 按版本升序就地迁移的设备字段
     * @param version 从此原始版本号开始（含本版本）应用登记的步骤
     */
    public void migrate(CompoundTag data, int version) {
        if (migrations.isEmpty()) {
            return;
        }
        for (Map.Entry<Integer, Consumer<CompoundTag>> entry : migrations.tailMap(version, true).entrySet()) {
            entry.getValue().accept(data);
        }
    }
}

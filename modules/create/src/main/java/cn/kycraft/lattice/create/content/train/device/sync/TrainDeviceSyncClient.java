package cn.kycraft.lattice.create.content.train.device.sync;

import com.mojang.logging.LogUtils;
import com.simibubi.create.content.trains.entity.Train;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceRegistry;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * 客户端每列车一份的设备状态镜像。
 *
 * <p>只保存原始同步 tag，不持有 Train 实例；查询走 {@link TrainDeviceState}。
 * 订阅结束时由 CLEAR 清理。设备增量只能应用在发送方指定的完整基线上。</p>
 */
public final class TrainDeviceSyncClient {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<UUID, TrainMirror> MIRROR = new HashMap<>();

    private TrainDeviceSyncClient() {
    }

    private static final class TrainMirror {
        final Map<ResourceLocation, Replica> systems = new HashMap<>();
        int sequence = Integer.MIN_VALUE;
    }

    // One authoritative network image. Installing it in a local object is independent of transport.
    private static final class Replica {
        CompoundTag image;
        int revision;
        WeakReference<TrainDeviceSystem> installed;
        long retryAt;
        int delay;

        void defer() {
            delay = delay == 0 ? 40 : Math.min(640, 2 * delay);
            retryAt = ticks + delay;
        }

        void install(@Nullable TrainDeviceSystem system, ResourceLocation id) {
            if (system == null || installed != null && installed.get() == system) return;
            try {
                system.readSyncTag(image.copy(), image.getInt("SchemaVersion"));
                installed = new WeakReference<>(system);
                delay = 0;
            } catch (RuntimeException failure) {
                if (delay == 0) LOGGER.warn("设备 {} 无法应用同步状态，将从本地完整镜像重试", id, failure);
                defer();
            }
        }
    }

    private static long ticks;

    /** Accept a decoded message on the client thread, retaining the image until the device exists. */
    public static void apply(TrainDeviceSyncPayload payload) {
        apply(payload, id -> null);
    }

    static void apply(TrainDeviceSyncPayload payload, Function<UUID, Train> trainResolver) {
        apply(payload, trainResolver, request -> PacketDistributor.sendToServer(request));
    }

    static void apply(TrainDeviceSyncPayload payload, Function<UUID, Train> trainResolver,
                      Consumer<TrainDeviceResyncRequest> requestFull) {
        if (payload.op() == TrainDeviceSyncPayload.Op.UNKNOWN) return;
        UUID trainId = payload.trainId();
        TrainMirror mirror = MIRROR.get(trainId);
        if (mirror != null && payload.sequence() <= mirror.sequence) return;
        if (payload.op() == TrainDeviceSyncPayload.Op.CLEAR) {
            MIRROR.remove(trainId);
            return;
        }
        ResourceLocation systemId = payload.systemId();
        if (systemId == null) return;
        if (mirror == null) {
            mirror = new TrainMirror();
            MIRROR.put(trainId, mirror);
        }
        mirror.sequence = payload.sequence();
        Replica device = mirror.systems.computeIfAbsent(systemId, ignored -> new Replica());
        if (payload.op() == TrainDeviceSyncPayload.Op.FULL) {
            if (device.image == null) device.delay = 0;
            device.image = payload.changed().copy();
        } else {
            if (device.image == null || device.revision != payload.baseSequence()) {
                invalidate(trainId, systemId, requestFull);
                return;
            }
            device.image = TrainDeviceSyncDiff.apply(device.image,
                    new TrainDeviceSyncDiff(payload.changed(), payload.removedKeys()));
        }
        device.revision = payload.sequence();
        device.installed = null;
        if (device.delay == 0 || device.retryAt <= ticks)
            device.install(resolve(trainResolver.apply(trainId), systemId), systemId);
    }

    /** Discard an invalid baseline and immediately request a replacement, even on an idle train. */
    public static void invalidate(UUID trainId, ResourceLocation systemId) {
        invalidate(trainId, systemId, request -> PacketDistributor.sendToServer(request));
    }

    static void invalidate(UUID trainId, ResourceLocation systemId, Consumer<TrainDeviceResyncRequest> requestFull) {
        TrainMirror mirror = MIRROR.get(trainId);
        if (mirror == null) return;
        Replica device = mirror.systems.computeIfAbsent(systemId, ignored -> new Replica());
        if (device.image == null && device.delay != 0) return;
        device.image = null;
        device.installed = null;
        device.delay = 0;
        device.defer();
        requestFull.accept(new TrainDeviceResyncRequest(trainId, systemId));
    }

    @Nullable
    public static CompoundTag getOrNull(UUID trainId, ResourceLocation systemId) {
        TrainMirror mirror = MIRROR.get(trainId);
        Replica device = mirror == null ? null : mirror.systems.get(systemId);
        CompoundTag tag = device == null ? null : device.image;
        return tag == null ? null : tag.copy();
    }

    public static boolean isTracking(UUID trainId) {
        return MIRROR.containsKey(trainId);
    }

    static void invalidateAll(Consumer<TrainDeviceResyncRequest> requestFull) {
        for (var entry : MIRROR.entrySet()) {
            for (ResourceLocation device : List.copyOf(entry.getValue().systems.keySet())) {
                invalidate(entry.getKey(), device, requestFull);
            }
        }
    }

    /** The connection has closed, so its subscriptions and pending requests no longer exist. */
    public static void clearAll() {
        MIRROR.clear();
        ticks = 0;
    }

    private static TrainDeviceSystem resolve(@Nullable Train train, ResourceLocation id) {
        if (train == null) return null;
        TrainDeviceManager manager = TrainDeviceManager.getManager(train);
        return manager == null ? null : manager.getSystem(TrainDeviceRegistry.get(id));
    }

    /** Call once per connected client tick. Only subscribed devices are visited. */
    public static void tick(Function<UUID, Train> trains) {
        tick((id, key) -> resolve(trains.apply(id), key), request -> PacketDistributor.sendToServer(request));
    }

    static void tick(BiFunction<UUID, ResourceLocation, TrainDeviceSystem> resolve,
                     Consumer<TrainDeviceResyncRequest> requestFull) {
        if (++ticks % 5 != 0) return;
        MIRROR.forEach((train, mirror) -> mirror.systems.forEach((id, device) -> {
            if (device.delay != 0 && device.retryAt > ticks) return;
            if (device.image == null) {
                device.defer();
                requestFull.accept(new TrainDeviceResyncRequest(train, id));
            } else {
                device.install(resolve.apply(train, id), id);
            }
        }));
    }
}

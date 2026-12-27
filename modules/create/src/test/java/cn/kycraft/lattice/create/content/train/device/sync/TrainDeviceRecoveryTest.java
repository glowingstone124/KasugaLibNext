package cn.kycraft.lattice.create.content.train.device.sync;

import io.netty.buffer.Unpooled;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.protocol.PacketFlow;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TrainDeviceRecoveryTest {
    private final UUID train = UUID.randomUUID();
    private final ResourceLocation device = ResourceLocation.fromNamespaceAndPath("test", "device");
    private final List<TrainDeviceResyncRequest> requests = new ArrayList<>();

    @BeforeEach
    void clear() {
        TrainDeviceSyncClient.clearAll();
    }

    private void receive(TrainDeviceSyncPayload payload) {
        TrainDeviceSyncClient.apply(payload, id -> null, requests::add);
    }

    private CompoundTag value(int value) {
        var tag = new CompoundTag();
        tag.putInt("value", value);
        return tag;
    }

    @Test
    void registersBothPlayChannelDirections() {
        assertNotNull(NetworkRegistry.getCodec(TrainDeviceSyncPayload.ID, ConnectionProtocol.PLAY, PacketFlow.CLIENTBOUND));
        assertNotNull(NetworkRegistry.getCodec(TrainDeviceResyncRequest.TYPE.id(), ConnectionProtocol.PLAY, PacketFlow.SERVERBOUND));
    }

    @Test
    void orphanAndMismatchedDeltasRequestOneFullAndDoNotPublishPartialState() {
        receive(TrainDeviceSyncPayload.delta(train, 9, 3, device, value(2), List.of()));
        receive(TrainDeviceSyncPayload.delta(train, 10, 9, device, value(3), List.of()));
        assertEquals(List.of(new TrainDeviceResyncRequest(train, device)), requests);
        assertNull(TrainDeviceSyncClient.getOrNull(train, device));
        var full = value(7);
        full.putString("unchanged", "keep");
        receive(TrainDeviceSyncPayload.full(train, 13, device, full));
        receive(TrainDeviceSyncPayload.delta(train, 20, 13, device, value(8), List.of()));
        var actual = TrainDeviceSyncClient.getOrNull(train, device);
        assertEquals("keep", actual.getString("unchanged"));
        assertEquals(8, actual.getInt("value"));
        receive(TrainDeviceSyncPayload.delta(train, 22, 21, device, value(9), List.of()));
        assertNull(TrainDeviceSyncClient.getOrNull(train, device));
        assertEquals(2, requests.size());
    }

    @Test
    void explicitInvalidationRequestsFullWithoutWaitingForAnotherPush() {
        receive(TrainDeviceSyncPayload.full(train, 1, device, value(8)));
        TrainDeviceSyncClient.invalidateAll(requests::add);
        TrainDeviceSyncClient.invalidate(train, device, requests::add);
        assertNull(TrainDeviceSyncClient.getOrNull(train, device));
        assertEquals(1, requests.size());
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            TrainDeviceResyncRequest.CODEC.encode(buffer, requests.getFirst());
            assertEquals(new TrainDeviceResyncRequest(train, device), TrainDeviceResyncRequest.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
        receive(TrainDeviceSyncPayload.full(train, 5, device, value(8)));
        assertEquals(8, TrainDeviceSyncClient.getOrNull(train, device).getInt("value"));
        receive(TrainDeviceSyncPayload.clear(train, 6));
        assertFalse(TrainDeviceSyncClient.isTracking(train));
    }

    @Test
    void failedFullIsRetriedAndOnlyTheInvalidatedSubscriberGetsAnotherFull() {
        var state = new TrainDeviceSyncManager.TrainSyncState();
        var sub = new TrainDeviceSyncManager.Subscription();
        var other = new TrainDeviceSyncManager.Subscription();
        List<TrainDeviceSyncPayload> sent = new ArrayList<>();
        var system = new TrainDeviceSystem(null) {
            boolean fail = true;

            @Override
            public void writeSyncTag(CompoundTag tag) {
                if (fail) throw new IllegalStateException("test failure");
                tag.putInt("value", 8);
            }
        };
        assertNull(state.snapshot(device, system));
        state.markDirty(device);
        assertTrue(state.dirty.isEmpty());
        state.retryFailed();
        assertTrue(state.dirty.remove(device));
        system.fail = false;
        var snapshot = state.snapshot(device, system);
        sub.send(train, device, snapshot, () -> ++state.sequence, sent::add);
        other.send(train, device, snapshot, () -> ++state.sequence, sent::add);
        sent.clear();

        sub.requestFull(device);
        sub.requestFull(device);
        sub.requestFull(ResourceLocation.fromNamespaceAndPath("test", "unknown"));
        var pending = new HashSet<ResourceLocation>();
        sub.collectRequests(pending);
        assertEquals(java.util.Set.of(device), pending);
        other.send(train, device, snapshot, () -> ++state.sequence, sent::add);
        assertTrue(sent.isEmpty());
        sub.send(train, device, snapshot, () -> ++state.sequence, sent::add);
        assertEquals(1, sent.size());
        assertEquals(TrainDeviceSyncPayload.Op.FULL, sent.getFirst().op());
        assertEquals(8, sent.getFirst().changed().getInt("value"));
    }

    private void advance(int ticks, TrainDeviceSystem instance) {
        for (int i = 0; i < ticks; i++)
            TrainDeviceSyncClient.tick((id, key) -> instance, requests::add);
    }

    @Test
    void lateReplacementAndLocalFailureReplayOnlyTheLatestImage() {
        var reads = new ArrayList<Integer>();
        class Target extends TrainDeviceSystem {
            boolean ready;
            Target(boolean ready) { super(null); this.ready = ready; }
            @Override public void readSyncTag(CompoundTag data, int version) {
                if (!ready) throw new IllegalStateException("pending");
                reads.add(data.getInt("value"));
                data.remove("value");
            }
        }
        receive(TrainDeviceSyncPayload.full(train, 1, device, value(5)));
        receive(TrainDeviceSyncPayload.delta(train, 2, 1, device, value(6), List.of()));
        advance(50, null);
        advance(50, new Target(true));
        var replacement = new Target(false);
        advance(5, replacement);
        replacement.ready = true;
        advance(60, replacement);
        assertEquals(List.of(6,6), reads);
        assertTrue(requests.isEmpty());
        assertEquals(6, TrainDeviceSyncClient.getOrNull(train, device).getInt("value"));
    }

    @Test
    void waitingForBaselineBacksOffAndStopsOnRecoveryOrClear() {
        receive(TrainDeviceSyncPayload.delta(train, 1, device, value(1), List.of()));
        advance(39, null);
        assertEquals(1, requests.size());
        advance(80, null);
        assertEquals(2, requests.size());
        advance(1, null);
        assertEquals(3, requests.size());
        receive(TrainDeviceSyncPayload.full(train, 2, device, value(2)));
        advance(900, null);
        assertEquals(3, requests.size());
        TrainDeviceSyncClient.invalidate(train,device,requests::add);
        receive(TrainDeviceSyncPayload.clear(train,3));
        advance(900, null);
        assertEquals(4, requests.size());
        assertFalse(TrainDeviceSyncClient.isTracking(train));
    }

    @Test
    void futureOperationHasNoEffectOnImageOrSequence() {
        receive(TrainDeviceSyncPayload.full(train, 1, device, value(7)));
        var buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            buffer.writeUUID(train).writeVarInt(42).writeVarInt(90).writeUtf("future");
            receive(TrainDeviceSyncPayload.CODEC.decode(buffer));
            assertFalse(buffer.isReadable());
            assertEquals(7, TrainDeviceSyncClient.getOrNull(train,device).getInt("value"));
            receive(TrainDeviceSyncPayload.delta(train, 2, device, value(8), List.of()));
            assertEquals(8, TrainDeviceSyncClient.getOrNull(train,device).getInt("value"));
            assertTrue(requests.isEmpty());
        } finally { buffer.release(); }
    }
}

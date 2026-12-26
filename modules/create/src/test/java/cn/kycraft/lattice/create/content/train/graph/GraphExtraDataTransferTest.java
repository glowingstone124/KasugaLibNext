package cn.kycraft.lattice.create.content.train.graph;

import cn.kycraft.lattice.create.content.train.signal.BoundarySegmentRegistry;
import cn.kycraft.lattice.create.content.train.signal.CustomTrackSegment;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GraphExtraDataTransferTest {
    private static final ResourceLocation FEATURE = ResourceLocation.fromNamespaceAndPath("test", "graph_transfer");
    static {
        BoundarySegmentRegistry.register(FEATURE,
                new EdgePointType<>(FEATURE, () -> { throw new AssertionError(); }),
                CustomTrackSegment::new);
    }
    private final TrackNode a = node(0);
    private final TrackNode b = node(10);
    private final TrackEdge ab = new TrackEdge(a, b, null, null);
    private final TrackEdge ba = new TrackEdge(b, a, null, null);
    private final RailwayData store = new RailwayData();
    private final UUID sourceId = UUID.randomUUID();
    private final UUID targetId = UUID.randomUUID();
    private final GraphExtraData source;
    private final GraphExtraData target;

    GraphExtraDataTransferTest() {
        store.createExtraData(sourceId);
        store.createExtraData(targetId);
        source = store.extraData.get(sourceId);
        target = store.extraData.get(targetId);
    }

    private static TrackNode node(int x) {
        return new TrackNode(new TrackNodeLocation(x, 0, 0).in(Level.OVERWORLD), x, new Vec3(0, 1, 0));
    }

    @Test
    void missingDirectionDoesNotBreakPruningOrSaving() {
        source.createEdge(ab);
        source.getEdgeData(ab).setBoundaryFeature(FEATURE, null); // A real cut on this edge.
        source.transfer(null, a, Map.of(b, ab), target);
        source.transfer(null, b, Map.of(a, ba), target);
        target.syncWithExternal(List.of(ab, ba));
        assertDoesNotThrow(() -> store.pruneUnreferencedSegments(List.of()));
        var saved = store.save(new CompoundTag(), null);
        var copy = RailwayData.load(saved, null).extraData.get(targetId);
        assertTrue(copy.getEdgeData(ab).hasCustomBoundaryInThisEdge(FEATURE));
        assertNotNull(copy.getEdgeData(ba));
    }

    @Test
    void replayedTransferWithMissingSourceKeepsValidTarget() {
        UUID section = UUID.randomUUID();
        source.getOrComputeEdgeData(ab).setBoundaryFeature(FEATURE, section);
        source.transfer(null, a, Map.of(b, ab), target);
        source.transfer(null, a, Map.of(b, ab), target);
        assertNull(source.getEdgeData(ab));
        assertNotNull(target.getEdgeData(ab));
        assertEquals(section, target.getEdgeData(ab).getBoundaryFeature(FEATURE));
    }

    @Test
    void repeatedConnectRetainsBothDirectionRecords() {
        UUID section = UUID.randomUUID();
        source.getOrComputeEdgeData(ab).setBoundaryFeature(FEATURE, section);
        source.getOrComputeEdgeData(ba).setBoundaryFeature(FEATURE, null);
        source.createEdge(ab);
        source.createEdge(ba);
        assertEquals(section, source.getEdgeData(ab).getBoundaryFeature(FEATURE));
        assertTrue(source.getEdgeData(ba).hasCustomBoundaryInThisEdge(FEATURE));
    }

    @Test
    void graphChangesReachSavedDataIncludingAfterReload() {
        store.setDirty(false);
        source.createEdge(ab);
        assertTrue(store.isDirty(), "new edge");
        store.setDirty(false);
        source.transfer(null, a, Map.of(b, ab), target);
        assertTrue(store.isDirty(), "split");
        var copy = RailwayData.load(store.save(new CompoundTag(), null), null);
        copy.setDirty(false);
        copy.extraData.get(targetId).transferAll(copy.extraData.get(sourceId));
        assertTrue(copy.isDirty(), "merge");
        assertNotNull(copy.extraData.get(sourceId).getEdgeData(ab));
        assertNull(copy.extraData.get(targetId).getEdgeData(ab));
        copy.setDirty(false);
        copy.extraData.get(sourceId).removeEdge(ab);
        assertTrue(copy.isDirty(), "disconnect");
    }
}

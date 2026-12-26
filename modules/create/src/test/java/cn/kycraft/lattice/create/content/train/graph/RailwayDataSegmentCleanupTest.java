package cn.kycraft.lattice.create.content.train.graph;

import cn.kycraft.lattice.create.content.train.signal.CustomTrackSegment;
import cn.kycraft.lattice.create.content.train.signal.ResourcePalette;
import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class RailwayDataSegmentCleanupTest {
    private static final ResourceLocation FEATURE =
            ResourceLocation.fromNamespaceAndPath("test", "track_circuit");

    private static final class ProbeSegment extends CustomTrackSegment {
        private final AtomicInteger removedCalls;

        ProbeSegment(UUID id, AtomicInteger removedCalls) {
            super(id);
            this.removedCalls = removedCalls;
        }

        @Override
        public void onRemoved() {
            removedCalls.incrementAndGet();
        }
    }

    @Test
    void repeatedBuildAndTeardownCyclesDoNotAccumulateSegments() {
        RailwayData data = new RailwayData();
        AtomicInteger removedCallbacks = new AtomicInteger();

        for (int cycle = 0; cycle < 4; cycle++) {
            UUID graphId = UUID.randomUUID();
            data.createExtraData(graphId);
            GraphExtraData graphData = data.extraData.get(graphId);

            for (int i = 0; i < 30; i++) {
                UUID segId = UUID.randomUUID();
                data.addSegment(FEATURE, segId, new ProbeSegment(segId, removedCallbacks));
                EdgeExtraData edge = new EdgeExtraData();
                edge.setBoundaryFeature(FEATURE, segId);
                TrackEdgeLocation loc =
                        new TrackEdgeLocation(
                                new TrackNodeLocation(cycle * 1000 + i * 2, 0, 0).in(Level.OVERWORLD),
                                new TrackNodeLocation(cycle * 1000 + i * 2 + 1, 0, 0).in(Level.OVERWORLD));
                graphData.addEdge(loc, edge);
            }

            assertEquals(
                    30,
                    data.getSegments(FEATURE).size(),
                    "cycle " + cycle + " should hold exactly 30 live segments");

            data.removeExtraData(graphId);
            int pruned = data.pruneUnreferencedSegments(List.of());
            assertEquals(30, pruned, "teardown of cycle " + cycle + " must prune all 30 segments");
            assertEquals(0, data.getSegments(FEATURE).size(), "no segments should remain after teardown");
        }

        assertEquals(120, removedCallbacks.get(), "every torn-down segment must receive onRemoved()");
    }

    @Test
    void prunePreservesSurvivingGraphSegmentsAndRemovesOrphans() {
        RailwayData data = new RailwayData();
        AtomicInteger removed = new AtomicInteger();

        UUID keepGraph = UUID.randomUUID();
        UUID dropGraph = UUID.randomUUID();
        data.createExtraData(keepGraph);
        data.createExtraData(dropGraph);

        List<UUID> keptIds = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            UUID id = UUID.randomUUID();
            keptIds.add(id);
            data.addSegment(FEATURE, id, new ProbeSegment(id, removed));
            EdgeExtraData edge = new EdgeExtraData();
            edge.setBoundaryFeature(FEATURE, id);
            data.extraData
                    .get(keepGraph)
                    .addEdge(
                            new TrackEdgeLocation(
                                    new TrackNodeLocation(i * 2, 0, 0).in(Level.OVERWORLD),
                                    new TrackNodeLocation(i * 2 + 1, 0, 0).in(Level.OVERWORLD)),
                            edge);
        }

        for (int i = 0; i < 7; i++) {
            UUID id = UUID.randomUUID();
            data.addSegment(FEATURE, id, new ProbeSegment(id, removed));
            EdgeExtraData edge = new EdgeExtraData();
            edge.setBoundaryFeature(FEATURE, id);
            data.extraData
                    .get(dropGraph)
                    .addEdge(
                            new TrackEdgeLocation(
                                    new TrackNodeLocation(100 + i * 2, 0, 0).in(Level.OVERWORLD),
                                    new TrackNodeLocation(100 + i * 2 + 1, 0, 0).in(Level.OVERWORLD)),
                            edge);
        }

        data.removeExtraData(dropGraph);
        assertEquals(7, data.pruneUnreferencedSegments(List.of()));
        assertEquals(7, removed.get());
        assertEquals(5, data.getSegments(FEATURE).size());
        for (UUID id : keptIds) {
            assertTrue(data.hasSegment(FEATURE, id));
        }
    }

    @Test
    void readClearsPreviousSegmentInstances() {
        RailwayData data = new RailwayData();
        AtomicInteger removed = new AtomicInteger();
        UUID stale = UUID.randomUUID();
        data.addSegment(FEATURE, stale, new ProbeSegment(stale, removed));
        assertEquals(1, data.getSegments(FEATURE).size());

        data.read(new CompoundTag(), new DimensionPalette(), new ResourcePalette());
        assertEquals(0, data.getSegments(FEATURE).size());
        assertFalse(data.hasSegment(FEATURE, stale));
    }

    @Test
    void edgeExtraDataTreatsEqualPassiveUuidAsPassive() {
        EdgeExtraData edge = new EdgeExtraData();
        UUID passiveCopy = new UUID(0L, 0L);
        assertNotSame(EdgeExtraData.passiveBoundaryGroup, passiveCopy);

        edge.setBoundaryFeature(FEATURE, UUID.randomUUID());
        edge.setBoundaryFeature(FEATURE, passiveCopy);
        assertEquals(EdgeExtraData.passiveBoundaryGroup, edge.getBoundaryFeature(FEATURE));
    }
}

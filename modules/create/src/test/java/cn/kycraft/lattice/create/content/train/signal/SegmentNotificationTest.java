package cn.kycraft.lattice.create.content.train.signal;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceProvider;
import cn.kycraft.lattice.create.content.train.graph.RailwayData;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import com.simibubi.create.AllBlocks;
import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.*;
import com.simibubi.create.content.trains.graph.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class SegmentNotificationTest {
    private static final ResourceLocation FEATURE = ResourceLocation.fromNamespaceAndPath("test", "section");

    private static final class ProbeTrain extends Train implements TrainDeviceProvider {
        final List<ResourceLocation> updates = new ArrayList<>();
        final List<TravellingPoint> contacts = new ArrayList<>();
        int scans;
        final TrainDeviceManager recorder = new TrainDeviceManager(null) {
            @Override
            public void onSegmentUpdated(ResourceLocation type) {
                updates.add(type);
            }
        };

        ProbeTrain(TrackGraph graph, TrackEdge... edges) {
            super(UUID.randomUUID(), null, graph,
                    List.of(new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0)),
                    List.of(), true, 0);
            for (TrackEdge e : edges) contacts.add(new TravellingPoint(e.node1, e.node2, e, .25, false));
        }

        @Override
        public TrainDeviceManager lattice$getDeviceManager() {
            return recorder;
        }

        @Override
        public void forEachTravellingPoint(Consumer<TravellingPoint> action) {
            scans++;
            contacts.forEach(action);
        }
    }

    private static TrackNode node(TrackGraph graph, int x) {
        var location = new TrackNodeLocation(x, 0, 0).in(Level.OVERWORLD);
        graph.loadNode(location, x, new Vec3(0, 1, 0));
        return graph.locateNode(location);
    }

    @Test
    void oneScanPerTrainAcrossBothDirectionsAndAllChangedEdges() {
        var graph = new TrackGraph();
        var start = node(graph, 0);
        var previous = start;
        var edges = new ArrayList<TrackEdge>();
        for (int i = 1; i <= 250; i++) {
            var next = node(graph, i);
            var ab = new TrackEdge(previous, next, null, null);
            var ba = new TrackEdge(next, previous, null, null);
            graph.putConnection(previous, next, ab);
            graph.putConnection(next, previous, ba);
            edges.add(ab);
            edges.add(ba);
            previous = next;
        }
        var spanning = new ProbeTrain(graph, edges.getFirst(), edges.getFirst(), edges.getLast());
        var reverse = new ProbeTrain(graph, edges.getLast());
        var unaffected = new ProbeTrain(graph, new TrackEdge(start, previous, null, null));
        var otherGraph = new ProbeTrain(new TrackGraph(), edges.getFirst());
        var propagator = new CustomTrackSegmentPropagator();
        propagator.railwayManager = new RailwayManager() {
            final RailwayData data = new RailwayData();
            @Override public RailwayData getData() { return data; }
        };
        var type = new EdgePointType<CustomBoundary>(FEATURE, () -> { throw new AssertionError(); });
        var saved = Create.RAILWAYS.trains;
        try {
            Create.RAILWAYS.trains = new HashMap<>();
            for (var train : List.of(spanning, reverse, unaffected, otherGraph))
                Create.RAILWAYS.trains.put(train.id, train);
            BoundarySegmentRegistry.BOUNDARY_TYPES.add(type);
            BoundarySegmentRegistry.FEATURE_LOCATION.put(type, FEATURE);
            var expected = BoundarySegmentRegistry.getBoundaries().stream()
                    .map(BoundarySegmentRegistry::getFeatureName).distinct().toList();
            propagator.notifyNewNode(graph, start);
            assertEquals(1, spanning.scans);
            assertEquals(1, reverse.scans);
            assertEquals(1, unaffected.scans);
            assertEquals(0, otherGraph.scans);
            assertEquals(expected, spanning.updates);
            assertEquals(expected, reverse.updates);
            assertTrue(unaffected.updates.isEmpty());
            assertTrue(otherGraph.updates.isEmpty());
            CustomTrackSegmentPropagator.notifyTrains(FEATURE, graph, edges.getFirst(), edges.getFirst(), null);
            assertEquals(2, spanning.scans);
            assertEquals(expected.size() + 1, spanning.updates.size());
            assertEquals(FEATURE, spanning.updates.getLast());
            assertEquals(expected, reverse.updates);
        } finally {
            Create.RAILWAYS.trains = saved;
            BoundarySegmentRegistry.BOUNDARY_TYPES.remove(type);
            BoundarySegmentRegistry.FEATURE_LOCATION.remove(type);
        }
    }

    @Test
    void midWalkFailureWithdrawsTheVisitedMembersAndRetriesBothEnds() {
        var data = new RailwayData();
        var propagator = new CustomTrackSegmentPropagator();
        var a = new CustomBoundary(propagator) {};
        var b = new CustomBoundary(propagator) {};
        var edge = new cn.kycraft.lattice.create.content.train.graph.EdgeExtraData();
        var first = UUID.randomUUID();
        var other = UUID.randomUUID();
        data.addSegment(FEATURE, first, new CustomTrackSegment(first));
        data.addSegment(FEATURE, other, new CustomTrackSegment(other));
        a.setSegmentAndUpdate(true, first);
        b.setSegmentAndUpdate(false, first);
        edge.setBoundaryFeature(FEATURE, other);
        var ends = List.of(new CustomTrackSegmentPropagator.End(a,true),
                new CustomTrackSegmentPropagator.End(b,false));
        assertTrue(CustomTrackSegmentPropagator.withdrawIncomplete(data, FEATURE, ends, List.of(edge)));
        assertTrue(data.getSegments(FEATURE).isEmpty());
        assertNull(a.getGroupId(true));
        assertNull(b.getGroupId(false));
        assertTrue(a.shouldUpdate(true) && b.shouldUpdate(false));
        assertEquals(cn.kycraft.lattice.create.content.train.graph.EdgeExtraData.passiveBoundaryGroup,
                edge.getBoundaryFeature(FEATURE));
        assertFalse(CustomTrackSegmentPropagator.withdrawIncomplete(data, FEATURE, ends, List.of(edge)));
    }
}

package cn.kycraft.lattice.create.content.train.signal;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.entity.Train;
import com.simibubi.create.content.trains.graph.*;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import cn.kycraft.lattice.create.CreateModBeans;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.graph.*;
import cn.kycraft.lattice.structure.Pair;
import net.createmod.catnip.data.Couple;
import net.createmod.catnip.data.Iterate;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

@Singleton()
@CreateModBeans
public class CustomTrackSegmentPropagator{
    @Inject()
    RailwayManager railwayManager;

    record End(CustomBoundary boundary, boolean side) {}

    /**
     * Resolves a connected circuit before publishing any of its sides. An incomplete graph
     * withdraws every visited side and edge together and schedules the affected sides for retry.
     */
    public void propagate(TrackGraph graph, CustomBoundary boundary, boolean direction) {
        ResourceLocation feature = BoundarySegmentRegistry.getFeatureName(boundary);
        RailwayData data = railwayManager.getData();
        var updates = new SegmentUpdates();
        var ends = new LinkedHashSet<End>();
        ends.add(new End(boundary, direction));
        var edges = new ArrayList<EdgeExtraData>();
        boolean complete = walk(graph, feature, boundary,
                (EdgePointType<? super CustomBoundary>) boundary.getType(), direction,
                pair -> {
                    CustomBoundary next = (CustomBoundary) pair.getSecond();
                    ends.add(new End(next, next.isPrimary(pair.getFirst())));
                    return true;
                }, edges::add, null, false, updates);
        if (!complete) {
            if (withdrawIncomplete(data, feature, ends, edges)) {
                for (End end : ends) Create.RAILWAYS.sync.pointAdded(graph, end.boundary);
                graph.markDirty();
                updates.send(graph);
            }
            return;
        }
        UUID id = UUID.randomUUID();
        CustomTrackSegment segment = BoundarySegmentRegistry.createSegment(boundary, id);
        var retired = new LinkedHashSet<UUID>();
        for (End end : ends) retired.add(end.boundary.getGroupId(end.side));
        for (EdgeExtraData edge : edges) retired.add(edge.getBoundaryFeature(feature));
        retired.remove(EdgeExtraData.passiveBoundaryGroup);
        for (UUID old : retired) data.removeSegment(feature, old);
        for (End end : ends) end.boundary.setSegmentAndUpdate(end.side, id);
        for (EdgeExtraData edge : edges) edge.setBoundaryFeature(feature, id);
        data.addSegment(feature, id, segment);
        for (End end : ends) Create.RAILWAYS.sync.pointAdded(graph, end.boundary);
        graph.markDirty();
        updates.send(graph);
    }

    static boolean withdrawIncomplete(RailwayData data, ResourceLocation feature,
                                      Collection<End> ends, Collection<EdgeExtraData> edges) {
        var retired = new LinkedHashSet<UUID>();
        for (End end : ends) {
            retired.add(end.boundary.getGroupId(end.side));
            end.boundary.setSegment(end.side, null);
            end.boundary.markDirty(end.side);
        }
        for (var edge : edges) {
            if (edge.hasCustomBoundaryInThisEdge(feature)) continue;
            retired.add(edge.getBoundaryFeature(feature));
            edge.setBoundaryFeaturePassive(feature);
        }
        retired.remove(null);
        retired.remove(EdgeExtraData.passiveBoundaryGroup);
        for (var id : retired) data.removeSegment(feature, id);
        return !retired.isEmpty();
    }

    /** Rechecks all registered boundary types at a node in a single train notification batch. */
    public void notifyNewNode(TrackGraph graph, TrackNode node){
        var updates = new SegmentUpdates();
        for (EdgePointType<? extends CustomBoundary> boundary : BoundarySegmentRegistry.getBoundaries()) {
            Deque<Couple<TrackNode>> frontier = new ArrayDeque<>();
            frontier.add(Couple.create(node, (TrackNode) null));
            ResourceLocation featureName = BoundarySegmentRegistry.getFeatureName(boundary);


            walk(graph, featureName, frontier, (EdgePointType<? super CustomBoundary>) boundary, (pair)->{
                TrackNode node1 = pair.getFirst();
                CustomBoundary customBoundaryInstance = (CustomBoundary) pair.getSecond();
                customBoundaryInstance.markDirty(customBoundaryInstance.isPrimary(node1));
                return false;
            }, (edge)->{
                if(!edge.hasCustomBoundaryInThisEdge(featureName)){
                    edge.setBoundaryFeature(featureName, EdgeExtraData.passiveBoundaryGroup);
                    return true;
                }
                return false;
            }, false, updates);
        }
        updates.send(graph);
    }

    /** Invalidates both sides before notifying trains that touched either side. */
    public void onRemoved(TrackGraph graph, CustomBoundary customBoundary) {
        ResourceLocation featureName = BoundarySegmentRegistry.getFeatureName(customBoundary);
        if (featureName == null) return;

        RailwayData data = railwayManager.getData();
        if (data == null) return;

        var updates = new SegmentUpdates();

        for(boolean front : Iterate.trueAndFalse){
            // A section bounded on the same edge has no intervening edge data to retire it.
            data.removeSegment(featureName, customBoundary.getGroupId(front));
            if (customBoundary.shouldUpdate(front))
                continue;
            walk(
                    graph,
                    featureName,
                    customBoundary,
                    (EdgePointType<? super CustomBoundary>) customBoundary.getType(),
                    front,
                    boundaryPair->{
                        CustomBoundary boundary = (CustomBoundary) boundaryPair.getSecond();
                        TrackNode node = boundaryPair.getFirst();
                        boundary.markDirty(boundary.isPrimary(node));
                        return false;
                    },edgeData -> {
                        if(!edgeData.hasCustomBoundaryInThisEdge(featureName)){
                            data.removeSegment(featureName, edgeData.getBoundaryFeature(featureName));
                            edgeData.setBoundaryFeature(featureName, EdgeExtraData.passiveBoundaryGroup);
                            return true;
                        }
                        return false;
                    },
                    null, false, updates
            );
        }
        // If Create migrates this boundary onto a rebuilt edge after node removal/merge,
        // both sides must re-propagate rather than keeping deleted segment UUIDs.
        for (boolean front : Iterate.trueAndFalse) {
            customBoundary.setSegment(front, null);
            customBoundary.markDirty(front);
        }
        updates.send(graph);
    }

    /**
     * Walks from one side of a boundary. Returning true from either predicate includes the
     * corresponding edge in the train update sent after traversal.
     */
    public void walk(
            TrackGraph graph,
            ResourceLocation featureName,
            CustomBoundary boundary,
            EdgePointType<? super CustomBoundary> boundaryEdgePointType,
            boolean front,
            Predicate<Pair<TrackNode, ? super CustomBoundary>> boundaryCallback,
            Predicate<EdgeExtraData> nonBoundaryCallback,
            Consumer<CustomBoundary> immedateBoundaryConsumer,
            boolean forCollection
    ) {

        var updates = new SegmentUpdates();
        walk(graph, featureName, boundary, boundaryEdgePointType, front, boundaryCallback,
                nonBoundaryCallback, immedateBoundaryConsumer, forCollection, updates);
        updates.send(graph);
    }

    private boolean walk(
            TrackGraph graph,
            ResourceLocation featureName,
            CustomBoundary boundary,
            EdgePointType<? super CustomBoundary> boundaryEdgePointType,
            boolean front,
            Predicate<Pair<TrackNode, ? super CustomBoundary>> boundaryCallback,
            Predicate<EdgeExtraData> nonBoundaryCallback,
            Consumer<CustomBoundary> immedateBoundaryConsumer,
            boolean forCollection, SegmentUpdates updates
    ) {

        Couple<TrackNodeLocation> edgeLocation = boundary.edgeLocation;
        Couple<TrackNode> startNodes = edgeLocation.map(graph::locateNode);
        Couple<TrackEdge> startEdges = startNodes.mapWithParams(
                (l1, l2) -> l1 == null || l2 == null ? null : graph.getConnectionsFrom(l1).get(l2),
                startNodes.swap());

        TrackNode node1 = startNodes.get(front);
        TrackNode node2 = startNodes.get(!front);
        TrackEdge startEdge = startEdges.get(front);
        TrackEdge oppositeEdge = startEdges.get(!front);

        if (startEdge == null || oppositeEdge == null) return false;

        if (!forCollection) {
            updates.add(featureName, startEdge);
            updates.add(featureName, oppositeEdge);
        }

        // Check for signal on the same edge

        CustomBoundary immediateBoundary = (CustomBoundary) startEdge.getEdgeData()
                .next(boundaryEdgePointType, boundary.getLocationOn(startEdge));
        if (immediateBoundary != null) {
            // On a shared edge each point has its own endpoint order. Approach the
            // target from the source node, just as for a boundary across a switch.
            if (immedateBoundaryConsumer != null) immedateBoundaryConsumer.accept(immediateBoundary);
            else boundaryCallback.test(Pair.of(startEdge.node1, immediateBoundary));
            return true;
        }

        // Search for any connected signals
        Deque<Couple<TrackNode>> frontier = new ArrayDeque<>();
        frontier.add(Couple.create(node2, node1));
        return walk(
                graph,
                featureName,
                frontier,
                boundaryEdgePointType,
                boundaryCallback,
                nonBoundaryCallback,
                forCollection, updates
        );
    }

    private boolean walk(
            TrackGraph graph,
            ResourceLocation featureName,
            Deque<Couple<TrackNode>> frontier,
            EdgePointType<? super CustomBoundary> boundaryEdgePointType,
            Predicate<Pair<TrackNode, ? super CustomBoundary>> circuitCallback,
            Predicate<EdgeExtraData> nonBoundaryCallback,
            boolean forCollection, SegmentUpdates updates
    ) {
        // Adapted from Create (Copyright (c) 2019 simibubi, MIT). See META-INF/licenses/lattice/rail-compat/Create-1.18.txt.
        // https://github.com/Creators-of-Create/Create/blob/mc1.18/dev/src/main/java/com/simibubi/create/content/trains/signal/SignalPropagator.java#L91
        Set<TrackEdge> visited = new HashSet<>();

        GraphExtraData graphExtraData = railwayManager.getData().withGraph(graph);

        while (!frontier.isEmpty()) {
            Couple<TrackNode> couple = frontier.removeFirst();
            TrackNode currentNode = couple.getFirst();
            TrackNode prevNode = couple.getSecond();

            EdgeWalk: for (Map.Entry<TrackNode, TrackEdge> entry : graph.getConnectionsFrom(currentNode)
                    .entrySet()) {
                TrackNode nextNode = entry.getKey();
                TrackEdge edge = entry.getValue();

                if (nextNode == prevNode)
                    continue;

                // already checked this edge
                if (!visited.add(edge))
                    continue;

                // chain signal: check if reachable
                if (forCollection && !graph.getConnectionsFrom(prevNode)
                        .get(currentNode)
                        .canTravelTo(edge))
                    continue;

                TrackEdge oppositeEdge = graph.getConnectionsFrom(nextNode)
                        .get(currentNode);
                if (oppositeEdge == null) return false;
                visited.add(oppositeEdge);

                for (boolean flip : Iterate.falseAndTrue) {
                    TrackEdge currentEdge = flip ? oppositeEdge : edge;
                    EdgeData signalData = currentEdge.getEdgeData();
                    EdgeExtraData extraData = graphExtraData.getOrComputeEdgeData(currentEdge);

                    // no boundary- update group of edge
                    if (!extraData.hasCustomBoundaryInThisEdge(featureName)) {
                        if (nonBoundaryCallback.test(extraData)) {
                            updates.add(featureName, currentEdge);
                        }
                        continue;
                    }

                    // other/own boundary found
                    CustomBoundary nextBoundary = (CustomBoundary) signalData.next(boundaryEdgePointType, 0);
                    if (nextBoundary == null) return false;
                    if (circuitCallback.test(Pair.of(currentNode, nextBoundary))) {
                        updates.add(featureName, edge);
                        updates.add(featureName, oppositeEdge);
                    }
                    continue EdgeWalk;
                }

                frontier.add(Couple.create(nextNode, currentNode));
            }
        }
        return true;
    }

    /** Sends one update per train with at least one wheel on a supplied directed edge. */
    public static void notifyTrains(ResourceLocation segmentType, TrackGraph graph, TrackEdge... edges) {
        var updates = new SegmentUpdates();
        for (TrackEdge edge : edges) updates.add(segmentType, edge);
        updates.send(graph);
    }

    // Local to a topology operation so nested updates and subsequent edits remain independent.
    private static final class SegmentUpdates {
        private final Map<ResourceLocation, Set<TrackEdge>> changes = new LinkedHashMap<>();

        void add(ResourceLocation feature, TrackEdge edge) {
            if (edge != null) {
                changes.computeIfAbsent(feature, key -> Collections.newSetFromMap(new IdentityHashMap<>()))
                        .add(edge);
            }
        }

        void send(TrackGraph graph) {
            if (changes.isEmpty()) return;
            Set<ResourceLocation> hits = new LinkedHashSet<>();
            for (Train train : Create.RAILWAYS.trains.values()) {
                if (train.graph != graph) continue;
                hits.clear();
                train.forEachTravellingPoint(point -> {
                    if (hits.size() == changes.size()) return;
                    for (var change : changes.entrySet()) {
                        if (change.getValue().contains(point.edge)) hits.add(change.getKey());
                    }
                });
                for (ResourceLocation type : hits) {
                    TrainDeviceManager.getManager(train).onSegmentUpdated(type);
                }
            }
        }
    }
}

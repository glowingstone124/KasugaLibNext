package cn.kycraft.lattice.create.mixins;

import com.simibubi.create.Create;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackGraph;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import com.simibubi.create.content.trains.signal.TrackEdgePoint;
import com.simibubi.create.content.trains.track.BezierConnection;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.create.content.train.graph.GraphExtraData;
import cn.kycraft.lattice.create.content.train.graph.RailwayData;
import cn.kycraft.lattice.create.content.train.graph.RailwayManager;
import cn.kycraft.lattice.create.content.train.signal.CustomBoundary;
import cn.kycraft.lattice.create.content.train.signal.CustomTrackSegmentPropagator;
import net.createmod.catnip.data.Couple;
import net.minecraft.world.level.LevelAccessor;
import net.neoforged.neoforge.common.util.Lazy;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

import javax.annotation.Nullable;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

@Mixin(value = TrackGraph.class, remap = false)
public abstract class TrackGraphMixin {

    @Unique private static Lazy<RailwayManager> railwayManager =
            Lazy.of(() -> Lattice.getBean(RailwayManager.class));

    @Unique private static Lazy<CustomTrackSegmentPropagator> segmentPropagator =
            Lazy.of(() -> Lattice.getBean(CustomTrackSegmentPropagator.class));

    @Shadow public abstract TrackNode getNode(int netId);

    @Shadow public abstract TrackNode locateNode(TrackNodeLocation position);

    @Shadow public abstract Map<TrackNode, TrackEdge> getConnectionsFrom(TrackNode node);

    @Shadow private Map<TrackNode, Map<TrackNode, TrackEdge>> connectionsByNode;

    @Inject(method = "transferAll", at = @At("TAIL"))
    public void onTransferAll(TrackGraph toOther, CallbackInfo ci){
        if (!RailwayManager.isServerThread()) return;
        GraphExtraData toOtherExtra = railwayManager.get().getData().withGraph(toOther);
        railwayManager.get().getData().withGraph(((TrackGraph) (Object)this)).transferAll(toOtherExtra);
    }

    @Inject(method = "transfer", at = @At("HEAD"), locals = LocalCapture.CAPTURE_FAILHARD)
    public void onTransfer(
            LevelAccessor level,
            TrackNode node,
            TrackGraph target,
            CallbackInfo ci
    ){
        if (level == null || level.isClientSide() || !RailwayManager.isServerThread())
            return;
        Map<TrackNode, TrackEdge> connections = this.getConnectionsFrom(node);
        GraphExtraData targetExtraData = railwayManager.get().getData().withGraph(target);
        railwayManager.get().getData().withGraph(((TrackGraph) (Object)this)).transfer(level, node, connections, targetExtraData);
    }

    @Inject(method = "connectNodes", at = @At("TAIL"))
    void onConnectNodes(
            LevelAccessor reader,
            TrackNodeLocation.DiscoveredLocation location,
            TrackNodeLocation.DiscoveredLocation location2,
            @Nullable BezierConnection turn,
            CallbackInfo ci
    ){
        if (!RailwayManager.isServerThread() || (reader != null && reader.isClientSide())) {
            return;
        }
        final TrackGraph $this = ((TrackGraph) (Object)this);
        TrackNode node1 = locateNode(location);
        TrackNode node2 = locateNode(location2);
        TrackEdge edge = $this.getConnection(Couple.create(node1, node2));
        TrackEdge edgeReverse = $this.getConnection(Couple.create(node2, node1));
        railwayManager.get().getData().withGraph($this).createEdge(edge);
        railwayManager.get().getData().withGraph($this).createEdge(edgeReverse);
    }

    @Inject(method = "removeNode", at = @At("HEAD"))
    void onRemoveNodes(
            @Nullable LevelAccessor reader,
            TrackNodeLocation location,
            CallbackInfoReturnable<Boolean> ci
    ){
        if (reader == null || reader.isClientSide() || !RailwayManager.isServerThread())
            return;
        RailwayData data = railwayManager.get().getData();
        if(data == null)
            return;
        TrackNode node = locateNode(location);
        if(node == null)
            return;
        final TrackGraph $this = ((TrackGraph) (Object)this);
        Map<TrackNode, TrackEdge> connections = getConnectionsFrom(node);
        Set<CustomBoundary> removedBoundaries = new LinkedHashSet<>();
        for (TrackEdge edge : connections.values()) {
            lattice$collectBoundaries(edge, removedBoundaries);
        }
        for (TrackNode fromNodes : connections.keySet()) {
            if (connectionsByNode.containsKey(fromNodes)) {
                TrackEdge edge = connectionsByNode.get(fromNodes).get(node);
                lattice$collectBoundaries(edge, removedBoundaries);
            }
        }
        CustomTrackSegmentPropagator propagator = segmentPropagator.get();
        for (CustomBoundary boundary : removedBoundaries) {
            propagator.onRemoved($this, boundary);
        }
        propagator.notifyNewNode($this, node);
        GraphExtraData graphData = data.withGraph($this);
        connections.forEach((_node,edge)->{
            graphData.removeEdge(edge);
        });
        // @TODO: Create's code, add MIT's LICENSE
        for (TrackNode fromNodes : connections.keySet())
            if (connectionsByNode.containsKey(fromNodes)) {
                TrackEdge edge = connectionsByNode.get(fromNodes).get(node);
                if (edge != null) {
                    graphData.removeEdge(edge);
                }
            }
    }

    @Inject(method = "removeNode", at = @At("TAIL"))
    void onRemoveNodesTail(
            @Nullable LevelAccessor reader,
            TrackNodeLocation location,
            CallbackInfoReturnable<Boolean> cir
    ){
        if (reader == null || reader.isClientSide() || !cir.getReturnValue() || !RailwayManager.isServerThread())
            return;
        RailwayData data = railwayManager.get().getData();
        if (data == null)
            return;
        final TrackGraph $this = ((TrackGraph) (Object) this);
        if (lattice$isServerGraph($this)) {
            data.pruneUnreferencedSegments(Create.RAILWAYS.trackNetworks.values());
        }
    }

    @Inject(method = "disconnectNodes", at = @At("HEAD"))
    void onDisconnectNodesHead(TrackNode node1, TrackNode node2, CallbackInfo ci) {
        final TrackGraph $this = ((TrackGraph) (Object) this);
        if (!lattice$isServerGraph($this))
            return;
        RailwayData data = railwayManager.get().getData();
        if (data == null)
            return;
        TrackEdge edge1 = getConnectionsFrom(node1).get(node2);
        TrackEdge edge2 = getConnectionsFrom(node2).get(node1);
        Set<CustomBoundary> removedBoundaries = new LinkedHashSet<>();
        lattice$collectBoundaries(edge1, removedBoundaries);
        lattice$collectBoundaries(edge2, removedBoundaries);
        CustomTrackSegmentPropagator propagator = segmentPropagator.get();
        for (CustomBoundary boundary : removedBoundaries) {
            propagator.onRemoved($this, boundary);
        }
        GraphExtraData graphData = data.withGraph($this);
        if (edge1 != null) graphData.removeEdge(edge1);
        if (edge2 != null) graphData.removeEdge(edge2);
    }

    @Inject(method = "disconnectNodes", at = @At("TAIL"))
    void onDisconnectNodesTail(TrackNode node1, TrackNode node2, CallbackInfo ci) {
        final TrackGraph $this = ((TrackGraph) (Object) this);
        if (!lattice$isServerGraph($this))
            return;
        RailwayData data = railwayManager.get().getData();
        if (data == null)
            return;
        CustomTrackSegmentPropagator propagator = segmentPropagator.get();
        if (node1 != null) propagator.notifyNewNode($this, node1);
        if (node2 != null) propagator.notifyNewNode($this, node2);
        data.pruneUnreferencedSegments(Create.RAILWAYS.trackNetworks.values());
    }

    @Unique
    private static void lattice$collectBoundaries(@Nullable TrackEdge edge, Set<CustomBoundary> out) {
        if (edge == null || edge.getEdgeData() == null)
            return;
        for (TrackEdgePoint point : edge.getEdgeData().getPoints()) {
            if (point instanceof CustomBoundary boundary) {
                out.add(boundary);
            }
        }
    }

    @Unique
    private static boolean lattice$isServerGraph(TrackGraph graph) {
        return RailwayManager.isServerThread() && Create.RAILWAYS != null
                && Create.RAILWAYS.trackNetworks != null
                && Create.RAILWAYS.trackNetworks.get(graph.id) == graph;
    }
}

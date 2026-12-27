package cn.kycraft.lattice.create.content.train.graph;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackNode;
import cn.kycraft.lattice.create.content.train.signal.ResourcePalette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.LevelAccessor;

import java.util.*;

public class GraphExtraData {
    private final Map<TrackEdgeLocation, EdgeExtraData> edgeExtraData = new HashMap<>();
    private final Runnable changed;

    /** Creates a detached graph for callers managing persistence themselves. */
    public GraphExtraData() {
        this(() -> {});
    }

    GraphExtraData(Runnable changed) {
        this.changed = changed;
    }

    /**
     * Moves the outgoing directed edges of a transferred node. A repeated transfer keeps any
     * record already present at the destination, including cuts stored inside that record.
     */
    public void transfer(
            LevelAccessor level,
            TrackNode node,
            Map<TrackNode, TrackEdge> connections,
            GraphExtraData targetExtraData
    ) {
        if (targetExtraData == this) return;
        for (TrackEdge edge : connections.values()) {
            EdgeExtraData data = removeEdge(edge);
            if (data == null) targetExtraData.createEdge(edge);
            else targetExtraData.addEdge(edge, data);
        }
    }

    public TrackEdgeLocation findLocationOf(EdgeExtraData data){
        for (Map.Entry<TrackEdgeLocation, EdgeExtraData> entry : edgeExtraData.entrySet()) {
            if(entry.getValue() == data){
                return entry.getKey();
            }
        }
        return null;
    }

    /** Transfers the graph's directed edge records to the surviving graph during a merge. */
    public void transferAll(GraphExtraData toOtherExtra) {
        if (toOtherExtra == this || edgeExtraData.isEmpty()) return;
        edgeExtraData.forEach(toOtherExtra::addEdge);
        edgeExtraData.clear();
        changed.run();
    }

    /** Ensures a directed edge has a record, retaining its section and extension data on reconnect. */
    public void createEdge(TrackEdge edge) {
        getOrComputeEdgeData(edge);
    }

    /** Installs a populated record for an ordered pair of endpoints. */
    public void addEdge(TrackEdgeLocation edge, EdgeExtraData data) {
        if (edgeExtraData.put(edge, Objects.requireNonNull(data)) != data) changed.run();
    }

    /** Installs a populated record for the supplied direction of travel. */
    public void addEdge(TrackEdge edge, EdgeExtraData data) {
        addEdge(TrackEdgeLocation.fromEdge(edge), data);
    }

    /** Detaches one direction, returning its previous record or null if it was absent. */
    public EdgeExtraData removeEdge(TrackEdge edge) {
        EdgeExtraData removed = edgeExtraData.remove(TrackEdgeLocation.fromEdge(edge));
        if (removed != null) changed.run();
        return removed;
    }

    /** Reconciles stored directions against all live directed edges of this graph on load. */
    public void syncWithExternal(Collection<TrackEdge> edges) {
        Set<TrackEdgeLocation> live = new HashSet<>();
        for (TrackEdge edge : edges) {
            TrackEdgeLocation location = TrackEdgeLocation.fromEdge(edge);
            live.add(location);
            edgeExtraData.computeIfAbsent(location, this::newRecord);
        }
        if (edgeExtraData.keySet().retainAll(live)) changed.run();
    }

    public EdgeExtraData getEdgeData(TrackEdge edge){
        return edgeExtraData.get(TrackEdgeLocation.fromEdge(edge));
    }

    /** Returns the existing directed record, creating and scheduling a save only on a miss. */
    public EdgeExtraData getOrComputeEdgeData(TrackEdge edge) {
        return edgeExtraData.computeIfAbsent(TrackEdgeLocation.fromEdge(edge), this::newRecord);
    }

    private EdgeExtraData newRecord(TrackEdgeLocation location) {
        changed.run();
        return new EdgeExtraData();
    }

    void collectReferencedSegments(Map<ResourceLocation, Set<UUID>> referenced) {
        for (EdgeExtraData data : edgeExtraData.values()) {
            data.collectReferencedSegments(referenced);
        }
    }

    public CompoundTag write(DimensionPalette dimensions, ResourcePalette resourcePalette) {
        CompoundTag tag = new CompoundTag();
        ListTag listTag = new ListTag();
        for (Map.Entry<TrackEdgeLocation, EdgeExtraData> entry : edgeExtraData.entrySet()) {
            CompoundTag entryTag = new CompoundTag();
            entryTag.put("Location", entry.getKey().write(dimensions));
            entryTag.put("Data", entry.getValue().write(resourcePalette));
            listTag.add(entryTag);
        }
        tag.put("EdgeExtraData", listTag);
        return tag;
    }

    /** Loads the graph using the supplied world palettes. */
    public void read(CompoundTag data, DimensionPalette dimensions, ResourcePalette resourcePalette) {
        read(data, dimensions, resourcePalette, new RailwayLoadReport());
    }

    void read(CompoundTag data, DimensionPalette dimensions, ResourcePalette resourcePalette, RailwayLoadReport report) {
        ListTag listTag = data.getList("EdgeExtraData", ListTag.TAG_COMPOUND);
        for(int i=0;i<listTag.size();i++){
            CompoundTag entryTag = listTag.getCompound(i);
            TrackEdgeLocation edgeLocation = TrackEdgeLocation.read(entryTag.getCompound("Location"), dimensions);
            EdgeExtraData extraData = edgeExtraData.computeIfAbsent(edgeLocation, (x)->new EdgeExtraData());
            extraData.read(entryTag.getCompound("Data"), resourcePalette, report);
        }
    }
}

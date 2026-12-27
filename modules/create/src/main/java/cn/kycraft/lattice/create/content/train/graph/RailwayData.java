package cn.kycraft.lattice.create.content.train.graph;

import com.simibubi.create.content.trains.graph.DimensionPalette;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackGraph;
import cn.kycraft.lattice.create.content.train.signal.BoundarySegmentRegistry;
import cn.kycraft.lattice.create.content.train.signal.CustomBoundary;
import cn.kycraft.lattice.create.content.train.signal.CustomTrackSegment;
import cn.kycraft.lattice.create.content.train.signal.ResourcePalette;
import net.createmod.catnip.data.Iterate;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.*;

public class RailwayData extends SavedData {

    public RailwayData() {}

    private record SegmentKey(ResourceLocation type, UUID id) {}
    private final Map<SegmentKey, CompoundTag> unreadable = new LinkedHashMap<>();
    private CompoundTag original;
    private RuntimeException loadFailure;

    void requireReadable() {
        if (loadFailure != null)
            throw new IllegalStateException("Cannot safely load railway data. Original NBT retained", loadFailure);
    }

    private Optional<RailwayLoadWarning> loadWarning = Optional.empty();

    Optional<RailwayLoadWarning> loadWarning() {
        return loadWarning;
    }

    HashMap<ResourceLocation, HashMap<UUID, CustomTrackSegment>> segmentInstances = new HashMap<>();

    public HashMap<UUID, GraphExtraData> extraData = new HashMap<>();

    /** Connects the graph's edge changes to this world's save cycle. */
    public void createExtraData(UUID graphId) {
        extraData.computeIfAbsent(graphId, id -> new GraphExtraData(this::setDirty));
    }

    public void removeExtraData(UUID graphId){
        if (this.extraData.remove(graphId) != null) {
            setDirty();
        }
    }


    public GraphExtraData withGraph(TrackGraph target) {
        if(this.extraData.containsKey(target.id)){
            return this.extraData.get(target.id);
        }else{
            createExtraData(target.id);
            return this.extraData.get(target.id);
        }
    }


    public void syncExtraData(Set<UUID> uuids) {
        Set<UUID> keySets = new HashSet<>(extraData.keySet());
        HashSet<UUID> shouldAddSets = new HashSet<>();
        for (UUID uuid : uuids) {
            if(keySets.contains(uuid)){
                keySets.remove(uuid);
            }else{
                shouldAddSets.add(uuid);
            }
        }
        shouldAddSets.forEach(this::createExtraData);
        keySets.forEach(this::removeExtraData);
        setDirty();
    }

    public CompoundTag write(DimensionPalette dimensions, ResourcePalette resourcePalette) {
        CompoundTag tag = new CompoundTag();
        ListTag extraDataTags = new ListTag();
        for (Map.Entry<UUID, GraphExtraData> entry : this.extraData.entrySet()) {
            CompoundTag graphExtraDataTag = new CompoundTag();
            graphExtraDataTag.putUUID("Id", entry.getKey());
            graphExtraDataTag.put("Data", entry.getValue().write(dimensions, resourcePalette));
            extraDataTags.add(graphExtraDataTag);
        }
        tag.put("ExtraData", extraDataTags);

        ListTag segmentListTag = new ListTag();
        for (Map.Entry<ResourceLocation, HashMap<UUID, CustomTrackSegment>> entry : segmentInstances.entrySet()) {
            for (Map.Entry<UUID, CustomTrackSegment> segmentEntry : entry.getValue().entrySet()) {
                CompoundTag segmentTag = new CompoundTag();
                segmentTag.putUUID("FeatureId", segmentEntry.getKey());
                segmentTag.putString("FeatureName", entry.getKey().toString());
                segmentTag.put("Data", segmentEntry.getValue().write());
                segmentListTag.add(segmentTag);
            }
        }
        unreadable.values().forEach(row -> segmentListTag.add(row.copy()));
        tag.put("Segments", segmentListTag);

        return tag;
    }

    /** Loads registered sections and extensions independently and reports unavailable type IDs. */
    public void read(CompoundTag compoundTag, DimensionPalette dimensions, ResourcePalette resourcePalette) {
        var loadReport = new RailwayLoadReport();
        setDirty();
        extraData.clear();
        segmentInstances.clear();
        unreadable.clear();
        ListTag extraDataTags = compoundTag.getList("ExtraData", Tag.TAG_COMPOUND);
        for(int i=0;i<extraDataTags.size();i++){
            CompoundTag tag = extraDataTags.getCompound(i);
            UUID id = tag.getUUID("Id");
            createExtraData(id);
            extraData.get(id).read(tag.getCompound("Data"), dimensions, resourcePalette, loadReport);
        }

        ListTag segmentListTag = compoundTag.getList("Segments", ListTag.TAG_COMPOUND);
        for(int i=0;i<segmentListTag.size();i++){
            CompoundTag segmentTag = segmentListTag.getCompound(i);
            ResourceLocation featureName = ResourceLocation.tryParse(segmentTag.getString("FeatureName"));
            if (!loadReport.hasSection(featureName)) continue;
            UUID featureId = segmentTag.getUUID("FeatureId");
            CustomTrackSegment segment;
            try {
                segment = BoundarySegmentRegistry.createSegmentByFeatureName(featureName, featureId);
                segment.read(segmentTag.getCompound("Data").copy());
            } catch (RuntimeException failure) {
                loadReport.failed(featureName, failure);
                unreadable.put(new SegmentKey(featureName, featureId), segmentTag.copy());
                continue;
            }
            addSegment(featureName, featureId, segment);
        }
        loadWarning = loadReport.warning();
    }

    /** Retires an older instance if a graph rebuild reuses its section ID. */
    public void addSegment(ResourceLocation featureName, UUID featureId, CustomTrackSegment segment){
        unreadable.remove(new SegmentKey(featureName, featureId));
        var old = segmentInstances.computeIfAbsent(featureName, (i)->new HashMap<>()).put(featureId, segment);
        if (old != null && old != segment) old.onRemoved();
        setDirty();
    }

    public void removeSegment(ResourceLocation featureName, UUID featureId) {
        if (featureName == null || featureId == null) return;
        if (unreadable.remove(new SegmentKey(featureName, featureId)) != null) setDirty();
        var segments = segmentInstances.get(featureName);
        if (segments == null) return;
        var removed = segments.remove(featureId);
        if (segments.isEmpty()) {
            segmentInstances.remove(featureName);
        }
        if (removed != null) {
            setDirty();
            removed.onRemoved();
        }
    }

    /**
     * Removes every segment that is no longer referenced by any surviving graph's edge data or
     * boundary edge points.
     */
    public int pruneUnreferencedSegments(Collection<TrackGraph> graphs) {
        if (segmentInstances.isEmpty()) return 0;
        Map<ResourceLocation, Set<UUID>> referenced = new HashMap<>();
        for (GraphExtraData graphData : extraData.values()) {
            graphData.collectReferencedSegments(referenced);
        }
        if (graphs != null) {
            List<EdgePointType<? extends CustomBoundary>> boundaryTypes =
                    BoundarySegmentRegistry.getBoundaries();
            for (TrackGraph graph : graphs) {
                if (graph == null) continue;
                for (EdgePointType<? extends CustomBoundary> boundaryType : boundaryTypes) {
                    ResourceLocation featureName =
                            BoundarySegmentRegistry.getFeatureName(boundaryType);
                    if (featureName == null) continue;
                    for (CustomBoundary boundary : graph.getPoints(boundaryType)) {
                        for (boolean front : Iterate.trueAndFalse) {
                            UUID id = boundary.getGroupId(front);
                            if (id != null && !EdgeExtraData.passiveBoundaryGroup.equals(id)) {
                                referenced
                                        .computeIfAbsent(featureName, k -> new HashSet<>())
                                        .add(id);
                            }
                        }
                    }
                }
            }
        }
        int removed = 0;
        for (ResourceLocation featureName : List.copyOf(segmentInstances.keySet())) {
            HashMap<UUID, CustomTrackSegment> segments = segmentInstances.get(featureName);
            if (segments == null || segments.isEmpty()) {
                segmentInstances.remove(featureName);
                continue;
            }
            Set<UUID> live = referenced.getOrDefault(featureName, Set.of());
            List<UUID> stale = new ArrayList<>();
            for (UUID id : segments.keySet()) {
                if (!live.contains(id)) stale.add(id);
            }
            for (UUID id : stale) {
                removeSegment(featureName, id);
                removed++;
            }
        }
        return removed;
    }

    public CustomTrackSegment getSegment(ResourceLocation featureName, UUID featureId) {
        if(!segmentInstances.containsKey(featureName))
            return null;
        return segmentInstances.get(featureName).get(featureId);
    }

    /** Stable iteration even when a listener changes track topology. */
    public List<CustomTrackSegment> getSegments(ResourceLocation featureName) {
        var segments = segmentInstances.get(featureName);
        return segments == null ? List.of() : List.copyOf(segments.values());
    }

    public boolean hasSegment(ResourceLocation featureName, UUID featureId){
        if(!segmentInstances.containsKey(featureName))
            return false;
        return segmentInstances.get(featureName).containsKey(featureId);
    }

    @Override
    public CompoundTag save(CompoundTag compoundTag, HolderLookup.Provider provider) {
        if (original != null) return original.copy();
        ResourcePalette palette = new ResourcePalette();
        DimensionPalette dimensions = new DimensionPalette();
        compoundTag.put("Data", this.write(dimensions, palette));
        dimensions.write(compoundTag);
        palette.write(compoundTag);
        return compoundTag;
    }

    public static RailwayData create() {
        return new RailwayData();
    }

    /**
     * Keeps undecodable registered extensions for a later load. If the container itself is
     * unreadable, retains the original NBT until the railway manager can fail outside
     * DimensionDataStorage's missing-file fallback.
     */
    public static RailwayData load(CompoundTag tag, HolderLookup.Provider provider) {
        RailwayData railwayData = new RailwayData();
        // DimensionDataStorage treats an escaping decode exception as a missing file.
        // Defer structural errors until the owner can stop startup outside that fallback.
        try {
            CompoundTag data = checkedData(tag);
            ResourcePalette palette = ResourcePalette.read(tag);
            DimensionPalette dimensions = DimensionPalette.read(tag);
            railwayData.read(data, dimensions, palette);
        } catch (RuntimeException failure) {
            railwayData = new RailwayData();
            railwayData.original = tag.copy();
            railwayData.loadFailure = failure;
        }
        return railwayData;
    }

    // getList/getCompound silently return empty containers on type mismatches.
    // Check only the railway envelope. Extension-specific payloads belong to their own readers.
    static CompoundTag checkedData(CompoundTag save) {
        list(save, "DimensionPalette", Tag.TAG_COMPOUND);
        list(save, "ResourcePalette", Tag.TAG_STRING);
        var data = compound(save, "Data");
        for (var row : list(data, "Segments", Tag.TAG_COMPOUND)) {
            var segment = (CompoundTag) row;
            if (!segment.hasUUID("FeatureId") || !segment.contains("FeatureName", Tag.TAG_STRING))
                throw new IllegalArgumentException("Invalid railway segment identity");
            compound(segment, "Data");
        }
        for (var row : list(data, "ExtraData", Tag.TAG_COMPOUND)) {
            var graph = (CompoundTag) row;
            if (!graph.hasUUID("Id")) throw new IllegalArgumentException("Invalid railway graph ID");
            for (var item : list(compound(graph, "Data"), "EdgeExtraData", Tag.TAG_COMPOUND)) {
                var edge = (CompoundTag) item;
                var location = compound(edge, "Location");
                compound(location, "First");
                compound(location, "Second");
                var fields = compound(edge, "Data");
                for (var group : list(fields, "BoundaryGroups", Tag.TAG_COMPOUND)) {
                    var entry = (CompoundTag) group;
                    if (!entry.contains("Id", Tag.TAG_INT)
                            || !entry.getBoolean("NullValue") && !entry.hasUUID("Value"))
                        throw new IllegalArgumentException("Invalid railway group");
                }
                for (var payload : list(fields, "Payload", Tag.TAG_COMPOUND)) {
                    var entry = (CompoundTag) payload;
                    if (!entry.contains("Id", Tag.TAG_INT)) throw new IllegalArgumentException("Invalid payload ID");
                    compound(entry, "Data");
                }
            }
        }
        return data;
    }

    private static CompoundTag compound(CompoundTag parent, String key) {
        if (parent.get(key) instanceof CompoundTag value) return value;
        throw new IllegalArgumentException("Expected railway compound " + key);
    }

    private static ListTag list(CompoundTag parent, String key, int type) {
        if (!parent.contains(key)) return new ListTag();
        if (parent.get(key) instanceof ListTag rows && (rows.isEmpty() || rows.getElementType() == type))
            return rows;
        throw new IllegalArgumentException("Invalid railway list " + key);
    }

    public void onEarlyGlobalTick(Level level) {
        for (HashMap<UUID, CustomTrackSegment> value : segmentInstances.values()) {
            for (CustomTrackSegment segment : value.values()) {
                segment.onEarlyGlobalTick();
            }
        }
    }
}

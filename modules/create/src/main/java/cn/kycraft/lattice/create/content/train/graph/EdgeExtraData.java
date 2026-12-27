package cn.kycraft.lattice.create.content.train.graph;

import cn.kycraft.lattice.create.content.train.signal.ResourcePalette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Stores signal segmentation and typed payload state for a Create track edge. Each boundary feature may inherit the graph group, select an explicit segment, or mark a custom boundary on this edge.
 */
public class EdgeExtraData {
    /**
     * All-zero UUID representing the graph's passive group; equality is by UUID value.
     */
    public static final UUID passiveBoundaryGroup = UUID.fromString("00000000-0000-0000-0000-000000000000");
    HashMap<ResourceLocation, UUID> customBoundaryGroups = new HashMap<>();
    HashMap<ResourceLocation, EdgeExtraPayload> payload = new HashMap<>();
    // Allocate recovery storage only on edges with an unreadable registered extension.
    private Map<ResourceLocation, CompoundTag> unreadable = Map.of();

    /**
     * Encodes per-feature group IDs and payloads into distinct lists, preserving explicit null boundaries.
     *
     * @param resourcePalette palette encoding feature identifiers
     * @return a new compound containing boundary groups and serialized payloads
     */
    public CompoundTag write(ResourcePalette resourcePalette) {
        CompoundTag tag = new CompoundTag();
        ListTag listTag = new ListTag();
        for (Map.Entry<ResourceLocation, UUID> entry : customBoundaryGroups.entrySet()) {
            CompoundTag entryTag = new CompoundTag();
            entryTag.putInt("Id", resourcePalette.encode(entry.getKey()));
            if(entry.getValue() == null){
                entryTag.putBoolean("NullValue", true);
            }else{
                entryTag.putUUID("Value", entry.getValue());
            }
            listTag.add(entryTag);
        }
        tag.put("BoundaryGroups", listTag);
        ListTag payloadTag = new ListTag();
        for (Map.Entry<ResourceLocation, EdgeExtraPayload> entry : payload.entrySet()) {
            CompoundTag entryTag = new CompoundTag();
            entryTag.putInt("Id", resourcePalette.encode(entry.getKey()));
            entryTag.put("Data", entry.getValue().write());
            payloadTag.add(entryTag);
        }
        unreadable.forEach((id, saved) -> {
            var row = saved.copy();
            row.putInt("Id", resourcePalette.encode(id));
            payloadTag.add(row);
        });
        tag.put("Payload", payloadTag);
        return tag;
    }

    /** Decodes a directed edge, retaining only records handled by installed extensions. */
    public void read(CompoundTag data, ResourcePalette resourcePalette) {
        read(data, resourcePalette, new RailwayLoadReport());
    }

    void read(CompoundTag data, ResourcePalette resourcePalette, RailwayLoadReport report) {
        customBoundaryGroups.clear();
        payload.clear();
        unreadable = Map.of();
        ListTag tag = data.getList("BoundaryGroups", Tag.TAG_COMPOUND);
        for(int i=0;i<tag.size();i++){
            CompoundTag entryTag = tag.getCompound(i);
            var feature = resourcePalette.decode(entryTag.getInt("Id"));
            if (!report.hasSection(feature)) continue;
            UUID value;
            if(!entryTag.getBoolean("NullValue")){
                value = entryTag.getUUID("Value");
            } else value = null;
            customBoundaryGroups.put(feature, value);
        }

        ListTag payloadTag = data.getList("Payload", Tag.TAG_COMPOUND);
        for(int i=0;i<payloadTag.size();i++){
            CompoundTag entryTag = payloadTag.getCompound(i);
            var id = resourcePalette.decode(entryTag.getInt("Id"));
            EdgeExtraPayloadType<?> type = report.payloadType(id);
            if (type == null) continue;
            try {
                var value = type.read(entryTag.getCompound("Data").copy());
                payload.put(id, Objects.requireNonNull(value, "Null railway payload"));
            } catch (RuntimeException failure) {
                report.failed(id, failure);
                if (unreadable.isEmpty()) unreadable = new HashMap<>();
                unreadable.put(id, entryTag.copy());
            }
        }
    }

    /**
     * Tests whether the feature has a usable inherited or explicit group on this edge.
     *
     * @param featureName boundary feature identifier
     * @return true for an absent mapping or a non-null group; false for an explicit null boundary
     */
    public boolean hasBoundaryFeature(ResourceLocation featureName) {
        return !customBoundaryGroups.containsKey(featureName) || customBoundaryGroups.get(featureName)!=null;
    }

    /**
     * Tests for the explicit null mapping that locates a custom boundary on the edge.
     *
     * @param featureName boundary feature identifier
     * @return true when the feature is present with a null group
     */
    public boolean hasCustomBoundaryInThisEdge(ResourceLocation featureName){
        return customBoundaryGroups.containsKey(featureName) && customBoundaryGroups.get(featureName)==null;
    }

    /**
     * Sets an explicit feature group. A UUID equal to the passive sentinel removes the entry; null marks a custom boundary on this edge.
     *
     * @param featureName boundary feature identifier
     * @param segmentId explicit group, passive sentinel or null boundary
     */
    public void setBoundaryFeature(ResourceLocation featureName, UUID segmentId) {
        if(Objects.equals(segmentId, passiveBoundaryGroup)){
            setBoundaryFeaturePassive(featureName);
            return;
        }
        customBoundaryGroups.put(featureName, segmentId);
    }

    /**
     * Looks up the stored boundary state before resolving it against a graph.
     *
     * @param featureName boundary feature identifier
     * @return the stored group, null for an explicit boundary, or the passive sentinel for an absent entry
     */
    public UUID getBoundaryFeature(ResourceLocation featureName) {
        return customBoundaryGroups.getOrDefault(featureName, passiveBoundaryGroup);
    }

    void collectReferencedSegments(Map<ResourceLocation, Set<UUID>> referenced) {
        for (Map.Entry<ResourceLocation, UUID> entry : customBoundaryGroups.entrySet()) {
            UUID id = entry.getValue();
            if (id != null && !passiveBoundaryGroup.equals(id)) {
                referenced.computeIfAbsent(entry.getKey(), k -> new HashSet<>()).add(id);
            }
        }
    }

    /**
     * Removes the stored boundary override so the feature uses the graph group.
     *
     * @param featureName boundary feature identifier
     */
    public void setBoundaryFeaturePassive(ResourceLocation featureName) {
        customBoundaryGroups.remove(featureName);
    }

    /**
     * Stores a payload keyed by its registered type identifier.
     *
     * @param payload payload instance to retain for this edge
     */
    public void setPayload(EdgeExtraPayload payload) {
        var id = EdgeExtraPayloadRegistry.getId(payload.getType());
        if (unreadable.containsKey(id)) unreadable.remove(id);
        this.payload.put(id, payload);
    }

    /**
     * Returns a cached payload or creates one with the registered type's factory on first access.
     *
     * @param featureName payload type identifier
     * @return the cached or newly created payload, or null when the type is absent or its saved data failed to decode
     */
    public EdgeExtraPayload getPayload(ResourceLocation featureName) {
        if (unreadable.containsKey(featureName)) return null;
        return payload.computeIfAbsent(featureName, (x)->{
            EdgeExtraPayloadType<?> type = EdgeExtraPayloadRegistry.get(featureName);
            if(type == null)
                return null;
            return (EdgeExtraPayload) type.create();
        });
    }

    /**
     * Reads an existing payload without invoking its factory.
     *
     * @param featureName payload type identifier
     * @return the installed payload when present
     */
    public Optional<EdgeExtraPayload> getPayloadOptional(ResourceLocation featureName) {
        return Optional.ofNullable(payload.get(featureName));
    }
}

package cn.kycraft.lattice.create.content.train.graph;

import com.simibubi.create.content.trains.graph.TrackGraph;
import cn.kycraft.lattice.create.content.train.signal.ResourcePalette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Graph;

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
        tag.put("Payload", payloadTag);
        return tag;
    }

    /**
     * Merges stored group entries and recognized payloads into the current maps. Entries absent from the input retain their existing values.
     *
     * @param data stored edge state
     * @param resourcePalette palette resolving encoded feature identifiers
     */
    public void read(CompoundTag data, ResourcePalette resourcePalette) {
        ListTag tag = data.getList("BoundaryGroups", Tag.TAG_COMPOUND);
        for(int i=0;i<tag.size();i++){
            CompoundTag entryTag = tag.getCompound(i);
            UUID value;
            if(!entryTag.getBoolean("NullValue")){
                value = entryTag.getUUID("Value");
            } else value = null;
            customBoundaryGroups.put(
                    resourcePalette.decode(entryTag.getInt("Id")),
                    value
            );
        }

        ListTag payloadTag = data.getList("Payload", Tag.TAG_COMPOUND);
        for(int i=0;i<payloadTag.size();i++){
            CompoundTag entryTag = payloadTag.getCompound(i);
            EdgeExtraPayloadType<?> type = EdgeExtraPayloadRegistry.get(resourcePalette.decode(entryTag.getInt("Id")));
            if(type == null)
                continue;
            EdgeExtraPayload payload = (EdgeExtraPayload) type.read(entryTag.getCompound("Data"));
            this.payload.put(resourcePalette.decode(entryTag.getInt("Id")), payload);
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

    /**
     * Resolves the feature's group against the owning graph.
     *
     * @param graph graph providing the default segment ID
     * @param featureName boundary feature identifier
     * @return the explicit non-passive group, or the graph ID for a missing, null or passive value
     */
    public UUID getEffectiveBoundaryFeature(TrackGraph graph, ResourceLocation featureName) {
        UUID id = customBoundaryGroups.get(featureName);
        if(id == null || passiveBoundaryGroup.equals(id)){
            return graph.id;
        }
        return id;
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
        this.payload.put(EdgeExtraPayloadRegistry.getId(payload.getType()), payload);
    }

    /**
     * Returns a cached payload or creates one with the registered type's factory on first access.
     *
     * @param featureName payload type identifier
     * @return the cached or newly created payload, or null when no type or value is available
     */
    public EdgeExtraPayload getPayload(ResourceLocation featureName) {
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

package cn.kycraft.lattice.create.content.train.graph;

import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;

/**
 * Resolves track-edge payload factories by feature ID and maps a payload type back to the ID used when storing it on an edge.
 */
public class EdgeExtraPayloadRegistry {
    /**
     * Forward registrations used to create a payload or read its saved compound for a feature.
     */
    protected static Map<ResourceLocation, EdgeExtraPayloadType<?>> registry = new HashMap<>();
    /**
     * Reverse registrations used to place a payload supplied by a caller under its feature ID.
     */
    protected static Map<EdgeExtraPayloadType<?>, ResourceLocation> reverseRegistry = new HashMap<>();

    /**
     * Records the ID-to-type and type-to-ID entries. Each map replaces its own key independently; registering distinct pairs once keeps the two lookups in agreement.
     *
     * @param <T> payload produced by the type
     * @param id feature ID used in the edge payload palette
     * @param type factory and reader for that feature
     */
    public static <T extends EdgeExtraPayload> void register(ResourceLocation id, EdgeExtraPayloadType<T> type) {
        registry.put(id, type);
        reverseRegistry.put(type, id);
    }

    /**
     * Looks up the reader and factory selected by a feature ID. The requested type parameter describes the registration known to the caller.
     *
     * @param <T> payload expected for this registration
     * @param id registered feature ID
     * @return current type for the ID, or {@code null} if absent
     */
    public static <T extends EdgeExtraPayload> EdgeExtraPayloadType<T> get(ResourceLocation id) {
        return (EdgeExtraPayloadType<T>) registry.get(id);
    }

    /**
     * Looks up the feature ID recorded for this payload type.
     *
     * @param type registered factory object
     * @return most recently registered ID for the type, or {@code null} if absent
     */
    public static ResourceLocation getId(EdgeExtraPayloadType<?> type) {
        return reverseRegistry.get(type);
    }
}

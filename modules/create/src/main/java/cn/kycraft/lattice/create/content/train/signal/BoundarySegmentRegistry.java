package cn.kycraft.lattice.create.content.train.signal;

import com.simibubi.create.content.trains.graph.EdgePointType;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.Objects;
import java.util.function.Function;

public class BoundarySegmentRegistry
{
    private static HashMap<ResourceLocation, Function<UUID, CustomTrackSegment>>
            CONSTRUCT_FUNCTION_BY_FEATRUE = new HashMap<>();
    public static HashMap<EdgePointType<? extends CustomBoundary>, ResourceLocation>
            FEATURE_LOCATION = new HashMap<>();

    public static HashMap<EdgePointType<? extends CustomBoundary>, Function<UUID, CustomTrackSegment>>
            CONSTRUCT_FUNCTION = new HashMap<>();

    public static HashSet<EdgePointType<? extends CustomBoundary>> BOUNDARY_TYPES = new HashSet<>();

    public static HashMap<ResourceLocation, HashSet<EdgePointType<?>>> UPDATE_LISTENERS = new HashMap<>();

    public static CustomTrackSegment createSegment(CustomBoundary boundary, UUID uuid){
        return CONSTRUCT_FUNCTION.get(boundary.getType()).apply(uuid);
    }

    /** Registers a unique boundary type and section factory before loading railway saves. */
    public static void register(
            ResourceLocation featureLocation,
            EdgePointType<? extends CustomBoundary> boundary,
            Function<UUID, CustomTrackSegment> constructor
    ){
        Objects.requireNonNull(featureLocation);
        Objects.requireNonNull(boundary);
        Objects.requireNonNull(constructor);
        if (CONSTRUCT_FUNCTION_BY_FEATRUE.containsKey(featureLocation) || FEATURE_LOCATION.containsKey(boundary))
            throw new IllegalArgumentException("Duplicate railway boundary registration " + featureLocation);
        FEATURE_LOCATION.put(boundary, featureLocation);
        CONSTRUCT_FUNCTION.put(boundary, constructor);
        CONSTRUCT_FUNCTION_BY_FEATRUE.put(featureLocation, constructor);
        BOUNDARY_TYPES.add(boundary);
    }

    public static void registerUpdateListener(
            ResourceLocation featureLocation,
            EdgePointType<? extends SegmentUpdateListener> listener
    ){
        UPDATE_LISTENERS.computeIfAbsent(featureLocation, (l)->new HashSet<>()).add(listener);
    }

    public static ResourceLocation getFeatureName(CustomBoundary boundary) {
        return FEATURE_LOCATION.get(boundary.getType());
    }

    public static ResourceLocation getFeatureName(EdgePointType<? extends CustomBoundary> boundaryType) {
        return FEATURE_LOCATION.get(boundaryType);
    }

    public static List<EdgePointType<? extends CustomBoundary>> getBoundaries(){
        return BOUNDARY_TYPES.stream().toList();
    }

    /** Returns whether the extension providing this saved section type is currently registered. */
    public static boolean hasFeature(ResourceLocation featureName) {
        return CONSTRUCT_FUNCTION_BY_FEATRUE.containsKey(featureName);
    }

    public static CustomTrackSegment createSegmentByFeatureName(ResourceLocation featureName, UUID uuid){
        return CONSTRUCT_FUNCTION_BY_FEATRUE.get(featureName).apply(uuid);
    }
}

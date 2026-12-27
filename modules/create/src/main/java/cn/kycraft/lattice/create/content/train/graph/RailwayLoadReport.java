package cn.kycraft.lattice.create.content.train.graph;

import cn.kycraft.lattice.create.content.train.signal.BoundarySegmentRegistry;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

final class RailwayLoadReport {
    private final Map<String, Integer> skipped = new TreeMap<>();

    boolean hasSection(ResourceLocation id) {
        if (BoundarySegmentRegistry.hasFeature(id)) return true;
        skip(id);
        return false;
    }

    EdgeExtraPayloadType<?> payloadType(ResourceLocation id) {
        var type = EdgeExtraPayloadRegistry.get(id);
        if (type == null) skip(id);
        return type;
    }

    void failed(ResourceLocation type, RuntimeException reason) {
        skip(type);
        com.mojang.logging.LogUtils.getLogger().error(
                "Cannot decode railway record {}. Preserving its original NBT for recovery", type, reason);
    }

    private void skip(ResourceLocation type) {
        skipped.merge(type == null ? "?" : type.toString(), 1, Integer::sum);
    }

    Optional<RailwayLoadWarning> warning() {
        return skipped.isEmpty() ? Optional.empty() : Optional.of(new RailwayLoadWarning(skipped));
    }
}

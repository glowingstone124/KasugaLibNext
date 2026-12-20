package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.source.LogicalPath;
import cn.kycraft.lattice.registration.data_driven.source.SourceDescriptor;

import java.util.Objects;

/**
 * Identifies an approved index manifest and the source from which it will be read during reload.
 *
 * @param source the source that supplied the manifest
 * @param sourceOrder the non-negative priority assigned to the source by the build
 * @param logicalPath the manifest path relative to that source
 */
public record LocatedIndexPath(
        SourceDescriptor source,
        int sourceOrder,
        LogicalPath logicalPath
) {
    /**
     * Records the manifest path and source priority.
     *
     * @throws NullPointerException if the source or path is null
     * @throws IllegalArgumentException if the order is negative
     */
    public LocatedIndexPath {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(logicalPath, "logicalPath");
        if (sourceOrder < 0) throw new IllegalArgumentException("sourceOrder must not be negative");
    }
}

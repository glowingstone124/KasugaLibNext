package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.source.LogicalPath;
import cn.kycraft.lattice.registration.data_driven.source.SourceDescriptor;

import java.util.Objects;

/**
 * One content path declared by an index manifest.
 *
 * @param source the source containing the declaration
 * @param sourceOrder the non-negative source priority assigned by the build
 * @param logicalPath the declared content path inside the source
 * @param jsonPointer the location of the path declaration in the manifest
 * @param domain the pipeline phase to which the path belongs
 */
public record LocatedContentPath(
        SourceDescriptor source,
        int sourceOrder,
        LogicalPath logicalPath,
        String jsonPointer,
        Domain domain
) {
    /**
     * Records the path and the provenance of its declaration.
     *
     * @throws NullPointerException if any reference component is null
     * @throws IllegalArgumentException if the source order is negative
     */
    public LocatedContentPath {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(logicalPath, "logicalPath");
        Objects.requireNonNull(jsonPointer, "jsonPointer");
        Objects.requireNonNull(domain, "domain");
        if (sourceOrder < 0) throw new IllegalArgumentException("sourceOrder must not be negative");
    }

    /** The phase that consumes the declared path. */
    public enum Domain {
        /** Content loaded during registration. */
        REGISTER,
        /** Content loaded during resource reload. */
        RELOAD
    }
}

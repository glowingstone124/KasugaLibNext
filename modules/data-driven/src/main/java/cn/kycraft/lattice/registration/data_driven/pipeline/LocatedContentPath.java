package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.source.LogicalPath;
import cn.kycraft.lattice.registration.data_driven.source.SourceDescriptor;

import java.util.Objects;

/**
 * One content path declared by an index manifest.
 *
 * @param source source descriptor containing the content
 * @param sourceOrder source priority used for overrides
 * @param logicalPath content path inside the source
 * @param jsonPointer JSON pointer to the declared content
 * @param domain pipeline domain that consumes the content
 */
public record LocatedContentPath(
        SourceDescriptor source,
        int sourceOrder,
        LogicalPath logicalPath,
        String jsonPointer,
        Domain domain
) {
    /** Validates the source provenance and pipeline domain. */
    public LocatedContentPath {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(logicalPath, "logicalPath");
        Objects.requireNonNull(jsonPointer, "jsonPointer");
        Objects.requireNonNull(domain, "domain");
        if (sourceOrder < 0) throw new IllegalArgumentException("sourceOrder must not be negative");
    }

    /** Domain that consumes the referenced content. */
    public enum Domain {
        /** Content applied during registration. */
        REGISTER,
        /** Content retained for reload handling. */
        RELOAD
    }
}

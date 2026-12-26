package cn.kycraft.lattice.core.resource.view;

import cn.kycraft.lattice.core.resource.identity.ResourcePaths;
import java.util.Objects;

/**
 * A logical lookup path with optional exact type and subtype constraints. This key does
 * not identify a particular provider.
 *
 * @param logicalPath validated relative path used for catalog lookup
 * @param expectedType required descriptor type, or empty for any type
 * @param expectedSubtype required descriptor subtype, or empty for any subtype
 */
public record ResourceKey(String logicalPath, String expectedType, String expectedSubtype) {
    /**
     * Creates a key without resolving it. Nonempty constraints are case-sensitive and
     * independent; an empty type does not disable a nonempty subtype.
     *
     * @param logicalPath relative logical path
     * @param expectedType expected type, or empty
     * @param expectedSubtype expected subtype, or empty
     * @throws NullPointerException if a path or constraint is null
     * @throws IllegalArgumentException if the logical path is invalid
     */
    public ResourceKey { ResourcePaths.path(logicalPath, false); Objects.requireNonNull(expectedType); Objects.requireNonNull(expectedSubtype); }
    /**
     * Creates a key without a subtype constraint.
     *
     * @param path relative logical path
     * @param type expected descriptor type, or empty for no type constraint
     */
    public ResourceKey(String path, String type) { this(path, type, ""); }
    /**
     * Checks this key's type and subtype constraints against the supplied descriptor. It
     * does not compare logical paths or select a different provider.
     *
     * @param descriptor metadata to check
     * @throws IllegalArgumentException if either nonempty constraint does not match exactly
     */
    public void check(ResourceDescriptor descriptor) {
        if (!expectedType.isEmpty() && !expectedType.equals(descriptor.type())
                || !expectedSubtype.isEmpty() && !expectedSubtype.equals(descriptor.subtype()))
            throw new IllegalArgumentException("TYPE_MISMATCH: " + descriptor.uri());
    }
}

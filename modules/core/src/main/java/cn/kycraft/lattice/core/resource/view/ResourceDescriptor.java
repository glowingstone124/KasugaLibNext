package cn.kycraft.lattice.core.resource.view;

import cn.kycraft.lattice.core.resource.identity.ResourcePaths;
import cn.kycraft.lattice.core.resource.identity.ResourceUri;
import cn.kycraft.lattice.core.resource.source.ResourceSourceDescriptor;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Metadata for one concrete resource in a catalog. The provider URI identifies the
 * file or derived child; the logical path is the key it shares with other providers
 * of the same resource. Queries can examine this record without opening the file.
 *
 * @param uri concrete provider file or child identity
 * @param source owner, source, root and precedence of the provider
 * @param logicalPath nonempty, relative path used for logical lookups and overlays
 * @param type classification, such as {@code "model"}
 * @param subtype more specific classification, such as {@code "glb"}; may be empty
 * @param typeEvidence how the classification was determined
 * @param tags labels matched by catalog queries
 * @param revision provider-supplied identifier of this content revision
 * @param size content length in bytes, or zero for empty content
 */
public record ResourceDescriptor(ResourceUri uri, ResourceSourceDescriptor source, String logicalPath,
                                 String type, String subtype, ResourceTypeDetector.Evidence typeEvidence,
                                 Set<String> tags, String revision, long size) {
    /**
     * Captures the descriptor and snapshots its tags. The URI and source must name the
     * same source and root; the logical path can differ from the provider file path.
     *
     * @param uri concrete provider file or child identity
     * @param source owner, source, root and precedence of the provider
     * @param logicalPath nonempty, relative path used for logical lookups and overlays
     * @param type classification, such as {@code "model"}
     * @param subtype more specific classification, such as {@code "glb"}; may be empty
     * @param typeEvidence how the classification was determined
     * @param tags labels matched by catalog queries
     * @param revision provider-supplied identifier of this content revision
     * @param size content length in bytes, or zero for empty content
     * @throws NullPointerException if a reference argument or a tag is null
     * @throws IllegalArgumentException if the logical path is invalid, the provider IDs differ, or the size is negative
     */
    public ResourceDescriptor {
        Objects.requireNonNull(uri); Objects.requireNonNull(source);
        ResourcePaths.path(logicalPath, false);
        Objects.requireNonNull(type); Objects.requireNonNull(subtype); Objects.requireNonNull(typeEvidence); Objects.requireNonNull(revision);
        tags = Set.copyOf(tags);
        if (!uri.sourceId().equals(source.sourceId()) || !uri.rootId().equals(source.rootId()) || size < 0)
            throw new IllegalArgumentException("Inconsistent provider identity");
    }

    /**
     * Takes the suffix following the last dot in the last slash-separated path
     * component and lowercases it using the root locale. A leading dot counts:
     * {@code ".env"} yields {@code "env"}.
     *
     * @param path path text to inspect
     * @return the lowercase suffix, or an empty string when the last component has no suffix
     * @throws NullPointerException if the path is null
     */
    public static String extension(String path) {
        int dot = path.lastIndexOf('.');
        return dot < path.lastIndexOf('/') || dot < 0 ? "" : path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * For a derived child, identifies the concrete provider file from which it comes.
     * The path stays intact; only the child key is removed.
     *
     * @return the containing file URI for a child, or empty when this descriptor already identifies a file
     */
    public java.util.Optional<ResourceUri> parentUri() {
        return uri.childKey().isEmpty() ? java.util.Optional.empty() : java.util.Optional.of(uri.parent());
    }
}

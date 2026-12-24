package cn.kycraft.lattice.core.resource.view;

import cn.kycraft.lattice.core.resource.identity.ResourcePaths;
import java.util.Set;

/**
 * Selects a page of concrete resource descriptors. The catalog applies visibility
 * first, then provider selection, then the path and metadata filters. In winner-only
 * mode a filtered-out winner does not expose a shadowed provider. Results are
 * ordered by logical path and, within a path, by ascending provider rank.
 *
 * @param prefix logical path to include together with descendants, or the empty root
 * @param type exact type to match, or an empty string for any type
 * @param subtype exact subtype to match, or an empty string for any subtype
 * @param tags labels that must <em>all</em> appear on a matching descriptor
 * @param sources allowed source IDs, or an empty set for any source
 * @param owners allowed owner IDs, or an empty set for any owner
 * @param allProviders whether to include all visible providers instead of only the highest-ranked one per path
 * @param offset number of matching descriptors to skip
 * @param limit maximum page size, from 1 to 10,000 inclusive
 */
public record ResourceQuery(String prefix, String type, String subtype, Set<String> tags,
                            Set<String> sources, Set<String> owners, boolean allProviders, int offset, int limit) {
    /**
     * Builds a query with immutable copies of its selector sets. Prefix matching is
     * segment-aware: {@code models/rail} includes that path and its descendants, not
     * {@code models/railcar}.
     *
     * @param prefix logical path to include together with descendants, or the empty root
     * @param type exact type to match, or an empty string for any type
     * @param subtype exact subtype to match, or an empty string for any subtype
     * @param tags labels that must <em>all</em> appear on a matching descriptor
     * @param sources allowed source IDs, or an empty set for any source
     * @param owners allowed owner IDs, or an empty set for any owner
     * @param allProviders whether to include all visible providers instead of only the highest-ranked one per path
     * @param offset number of matching descriptors to skip
     * @param limit maximum page size, from 1 to 10,000 inclusive
     * @throws NullPointerException if the prefix, a selector set or an element of a selector set is null
     * @throws IllegalArgumentException if the prefix is invalid, either type filter is null,
     *     the offset is negative, or the limit is outside the supported range
     */
    public ResourceQuery {
        ResourcePaths.path(prefix, true);
        if (type == null || subtype == null || offset < 0 || limit < 1 || limit > 10_000)
            throw new IllegalArgumentException("Invalid query or query budget");
        tags = Set.copyOf(tags); sources = Set.copyOf(sources); owners = Set.copyOf(owners);
    }
    /**
     * Selects the first page across all visible providers, including providers shadowed
     * at the same logical path, with no path, type or label filters.
     *
     * @param limit maximum number of descriptors, from 1 to 10,000 inclusive
     * @return the unfiltered query at offset zero
     * @throws IllegalArgumentException if the limit is outside the supported range
     */
    public static ResourceQuery all(int limit) { return new ResourceQuery("", "", "", Set.of(), Set.of(), Set.of(), true, 0, limit); }
}

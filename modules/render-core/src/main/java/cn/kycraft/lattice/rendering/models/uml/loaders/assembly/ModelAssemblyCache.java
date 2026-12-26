package cn.kycraft.lattice.rendering.models.uml.loaders.assembly;

import cn.kycraft.lattice.rendering.models.uml.structure.Model;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Bounded, access-ordered cache for shared CPU geometry and rigs. Request lookup, assembly and eviction run under the cache lock; a later caller can reuse a retained successful result.
 */
public final class ModelAssemblyCache {
    private final int maximumEntries;
    private final long maximumVertices;
    private final ModelAssembler assembler;
    private final Map<ModelAssembly.Request, ModelAssembly> entries = new LinkedHashMap<>(16, 0.75f, true);
    private long vertices, hits, misses, builds;

    /** Creates a 32-entry, one-million-vertex cache using the standard assembler. */
    public ModelAssemblyCache() { this(32, 1_000_000, ModelAssembler.standard()); }
    /**
     * Creates an access-ordered cache bounded by both retained entries and output vertices.
     *
     * @param maximumEntries maximum number of retained requests, at least one
     * @param maximumVertices maximum total retained output vertices, at least one
     * @throws IllegalArgumentException if either limit is less than one
     */
    public ModelAssemblyCache(int maximumEntries, long maximumVertices) {
        this(maximumEntries, maximumVertices, ModelAssembler.standard());
    }
    /**
     * Creates a bounded CPU assembly cache using the supplied assembler on misses.
     *
     * @param maximumEntries maximum number of retained requests, at least one
     * @param maximumVertices maximum total retained output vertices, at least one
     * @param assembler implementation that must return an assembly for the requested key
     * @throws IllegalArgumentException if either limit is less than one
     * @throws NullPointerException if the assembler is null
     */
    public ModelAssemblyCache(int maximumEntries, long maximumVertices, ModelAssembler assembler) {
        if (maximumEntries < 1 || maximumVertices < 1) throw new IllegalArgumentException("positive cache limits required");
        this.maximumEntries = maximumEntries; this.maximumVertices = maximumVertices;
        this.assembler = Objects.requireNonNull(assembler, "assembler");
    }

    /**
     * Looks up or builds an assembly while holding this cache’s lock. A hit updates recency. An oversized result is returned without being retained; otherwise, least-recently used entries are evicted until both limits are met.
     *
     * @param request assembly request, including source object identities and revisions
     * @return the retained or newly built assembly
     * @throws NullPointerException if the request or assembler result is null
     * @throws IllegalArgumentException if the returned assembly describes a different request
     */
    public synchronized ModelAssembly getOrAssemble(ModelAssembly.Request request) {
        Objects.requireNonNull(request, "request");
        ModelAssembly current = entries.get(request);
        if (current != null) { hits++; return current; }
        misses++;
        ModelAssembly result = Objects.requireNonNull(assembler.assemble(request), "assembler returned null");
        if (!request.equals(result.request())) throw new IllegalArgumentException("assembler returned a different request");
        builds++;
        int count = result.model().getVertices().length;
        if (count > maximumVertices) return result; // Usable result, but too large to retain.
        entries.put(request, result); vertices += count;
        var iterator = entries.entrySet().iterator();
        while (entries.size() > maximumEntries || vertices > maximumVertices) {
            var eldest = iterator.next();
            vertices -= eldest.getValue().model().getVertices().length;
            iterator.remove();
        }
        return result;
    }

    /**
     * Evicts requests that reference this exact source model in any part.
     *
     * @param source model object to match by identity
     * @return number of retained assemblies removed
     */
    public synchronized int invalidate(Model source) {
        return invalidate(request -> request.parts().stream().anyMatch(part -> part.source().model() == source));
    }
    /**
     * Evicts requests that include the specified part ID, including the body ID.
     *
     * @param partId part ID to match by string equality
     * @return number of retained assemblies removed
     */
    public synchronized int invalidate(String partId) {
        return invalidate(request -> request.parts().stream().anyMatch(part -> part.id().equals(partId)));
    }
    private int invalidate(Predicate<ModelAssembly.Request> match) {
        int removed = 0;
        var iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            if (match.test(entry.getKey())) {
                vertices -= entry.getValue().model().getVertices().length;
                iterator.remove(); removed++;
            }
        }
        return removed;
    }
    /**
     * Clears retained entries and vertex occupancy while preserving cumulative hit, miss and build counts.
     */
    public synchronized void clear() { entries.clear(); vertices = 0; }
    /**
     * Captures occupancy and cumulative counters under the cache lock. A miss is counted before assembly; builds count matching, non-null results, including ones too large to retain.
     *
     * @return an immutable snapshot of this cache’s counters and occupancy
     */
    public synchronized Stats stats() { return new Stats(hits, misses, builds, entries.size(), vertices); }
    /**
     * Cache counters and current occupancy.
     *
     * @param hits successful cache lookups
     * @param misses lookups that required assembly
     * @param builds completed assemblies
     * @param entries retained cache entries
     * @param vertices total vertices retained in the cache
     */
    public record Stats(long hits, long misses, long builds, int entries, long vertices) {}
}

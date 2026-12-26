package cn.kycraft.lattice.rendering.models.uml.loaders.assembly;

import cn.kycraft.lattice.rendering.models.uml.structure.Model;

import java.util.*;
import java.util.function.Function;

/**
 * Tracks resource recipes and their last complete results, using a shared CPU assembly cache supplied by the host.
 *
 * @param <K> source resource key type
 * @param <I> recipe identifier type
 */
public final class ModelAssemblyRegistry<K, I> {
    private final Function<? super K, ModelAssembly.Source> sources;
    private final ModelAssemblyCache cache;
    private final Map<I, ModelAssemblyDefinition<K>> definitions = new LinkedHashMap<>();
    private final Map<I, ModelAssembly> resolved = new LinkedHashMap<>();

    /**
     * Creates an empty recipe registry.
     *
     * @param sources lookup supplying a model and revision or null while publication is pending
     * @param cache cache used to build new complete requests
     * @throws NullPointerException if the source lookup or cache is null
     */
    public ModelAssemblyRegistry(Function<? super K, ModelAssembly.Source> sources, ModelAssemblyCache cache) {
        this.sources = Objects.requireNonNull(sources); this.cache = Objects.requireNonNull(cache);
    }
    /**
     * Adds or replaces a recipe under its ID. A previous complete result remains tracked until a later successful resolution, invalidation or removal.
     *
     * @param id non-null recipe ID
     * @param definition resource-keyed assembly recipe
     * @throws NullPointerException if the ID or recipe is null
     */
    public void register(I id, ModelAssemblyDefinition<K> definition) {
        definitions.put(Objects.requireNonNull(id), Objects.requireNonNull(definition));
    }
    /**
     * Looks up the recipe currently registered under an ID.
     *
     * @param id recipe identifier
     * @return the recipe, or null if the ID is absent
     */
    public ModelAssemblyDefinition<K> definition(I id) { return definitions.get(id); }
    /**
     * Exposes the registry in insertion order. The view reflects subsequent registrations and removals.
     *
     * @return an unmodifiable live map of recipe definitions
     */
    public Map<I, ModelAssemblyDefinition<K>> definitions() { return Collections.unmodifiableMap(definitions); }
    /**
     * Forgets the recipe and its last complete registry result. Shared cache entries remain available under their requests.
     *
     * @param id recipe identifier
     * @return true if a definition was removed
     */
    public boolean remove(I id) { resolved.remove(id); return definitions.remove(id) != null; }

    /**
     * Resolves current sources. An unchanged complete request reuses the registry’s previous assembly without consulting the cache. A pending replacement keeps the previous complete result tracked for dependency inspection.
     *
     * @param id registered recipe ID to resolve
     * @return the current complete assembly, or null for an unknown ID or a missing source
     */
    public ModelAssembly resolve(I id) {
        ModelAssemblyDefinition<K> definition = definitions.get(id);
        if (definition == null) return null;
        ModelAssembly.Request request = definition.resolve(sources);
        if (request == null) return null;
        ModelAssembly previous = resolved.get(id);
        if (previous != null && previous.request().equals(request)) return previous;
        ModelAssembly next = cache.getOrAssemble(request);
        resolved.put(id, next);
        return next;
    }

    /**
     * Finds the recipes whose last complete results directly reference the exact model, leaving recipes and cached results unchanged.
     *
     * @param source source model to match by identity
     * @return an unmodifiable set of matching recipe IDs
     */
    public Set<I> dependentIds(Model source) {
        Set<I> affected = new LinkedHashSet<>();
        resolved.forEach((id, assembly) -> {
            if (assembly.request().parts().stream().anyMatch(part -> part.source().model() == source)) affected.add(id);
        });
        return Set.copyOf(affected);
    }

    /**
     * Drops the registry’s dependent complete results and invalidates every matching entry in the supplied cache. Recipes remain available for later resolution.
     *
     * @param source retiring source model, matched by identity
     * @return the registry IDs whose complete results used the source
     */
    public Set<I> invalidate(Model source) {
        Set<I> affected = dependentIds(source);
        cache.invalidate(source);
        affected.forEach(resolved::remove);
        return affected;
    }
    /**
     * Clears retained registry results and the supplied assembly cache, preserving definitions and cumulative cache counters.
     */
    public void clearResolved() { resolved.clear(); cache.clear(); }
    /**
     * Captures occupancy and cumulative hit/miss/build counts for the supplied cache.
     *
     * @return a point-in-time cache snapshot
     */
    public ModelAssemblyCache.Stats cacheStats() { return cache.stats(); }
}

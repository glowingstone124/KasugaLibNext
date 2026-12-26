package cn.kycraft.lattice.scripting;

import jakarta.inject.Singleton;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.Supplier;

/** Registry that selects script engines by id or supported language name. */
@Singleton()
public class ScriptEngineRegistry {

    /**
     * Engine identifier paired with its language selection priority.
     *
     * @param name registered engine identifier
     * @param priority language selection priority
     */
    protected record EngineNameWithPriority(ResourceLocation name, int priority) implements Comparable<EngineNameWithPriority> {
        /**
         * Compares descending priority for the language queue.
         *
         * @param o another registered language candidate
         * @return negative if this candidate has higher priority, zero for equal priorities,
         *         or positive if this candidate has lower priority
         */
        @Override
        public int compareTo(EngineNameWithPriority o) {
            return Integer.compare(o.priority, this.priority);
        }
    }

    /**
     * Engine and identifier selected by a registry lookup.
     *
     * @param engineType selected engine configuration
     * @param engineName registered identifier of the selected engine
     */
    public record EngineResolveResult(
            ScriptEngineType<?> engineType,
            ResourceLocation engineName
    ) { }

    /** Engines indexed by registered identifier. */
    protected Map<ResourceLocation, ScriptEngineType<?>> scriptEngines = new HashMap<>();

    /** Engine identifiers grouped by supported language name. */
    protected Map<String, PriorityQueue<EngineNameWithPriority>> engineLanguages = new HashMap<>();

    /** Creates an empty engine registry. */
    public ScriptEngineRegistry() {
    }

    /**
     * Resolves a registered identifier before trying the exact language name. An exact
     * identifier uses only its current configuration. Language lookup returns the first
     * available registered configuration in queue traversal order. When every candidate
     * has a loading issue, callers may request the first one to inspect its diagnostics.
     *
     * @param requiredEngine engine identifier or language name from package metadata
     * @param allowLoadingIssueWhenNoEnginePresent whether to return the matching unavailable
     *         configuration when the lookup finds no available engine
     * @return selected engine configuration, or {@code null} when no eligible match exists
     */
    public ScriptEngineType<?> resolve(String requiredEngine, boolean allowLoadingIssueWhenNoEnginePresent) {
        ResourceLocation location = ResourceLocation.tryParse(requiredEngine);
        if(location != null && scriptEngines.containsKey(location)) {
            if(!allowLoadingIssueWhenNoEnginePresent) {
                ScriptEngineType<?> engineType = scriptEngines.get(location);
                if(!engineType.loadingIssues.isEmpty()) {
                    return null;
                }
            }
            return scriptEngines.get(location);
        }
        PriorityQueue<EngineNameWithPriority> queue = engineLanguages.get(requiredEngine);
        ScriptEngineType<?> firstWithIssue = null;
        if(queue != null && !queue.isEmpty()) {
            for (EngineNameWithPriority engineNameWithPriority : queue) {
                ScriptEngineType<?> engineType = scriptEngines.get(engineNameWithPriority.name);
                if(firstWithIssue == null) {
                    firstWithIssue = engineType;
                }
                if(!engineType.loadingIssues.isEmpty()) {
                    continue;
                }
                return engineType;
            }
        }
        if(allowLoadingIssueWhenNoEnginePresent && firstWithIssue != null) {
            return firstWithIssue;
        }
        return null;
    }

    /**
     * Associates an identifier with its current configuration and adds that identifier to
     * each supplied language queue. Existing language associations for the same identifier
     * continue to resolve through the updated configuration.
     *
     * @param location registered engine identifier
     * @param types exact language names accepted by this registration
     * @param engineType configuration returned for the identifier
     * @param priority numeric queue priority for each new language association; higher values lead the queue
     */
    public void register(ResourceLocation location, List<String> types, ScriptEngineType<?> engineType, int priority) {
        scriptEngines.put(location, engineType);
        for(String type : types) {
            engineLanguages.computeIfAbsent(type, (i) -> new PriorityQueue<>()).add(new EngineNameWithPriority(
                    location,
                    priority
            ));
        }
    }
}

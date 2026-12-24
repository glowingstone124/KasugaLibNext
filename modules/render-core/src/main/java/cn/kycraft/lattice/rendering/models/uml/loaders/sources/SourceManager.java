package cn.kycraft.lattice.rendering.models.uml.loaders.sources;

import lombok.Getter;

import java.util.HashMap;
import java.util.Optional;

/**
 * Groups named sources that produce the same result type and dispatches a read to the first source that accepts its identifier.
 *
 * @param <R> resource value produced by a source in this manager
 */
@Getter
public abstract class SourceManager<R> {

    /**
     * Source category to which this manager belongs.
     */
    private final SourceType type;

    /**
     * Registration name of this manager.
     */
    private final String name;

    /**
     * Live name-to-source registry.
     */
    private final HashMap<String, Source<?, R>> sources;

    /**
     * Creates an empty manager for the specified category.
     *
     * @param type source category
     * @param name manager registration name
     */
    public SourceManager(SourceType type, String name) {
        this.type = type;
        this.sources = new HashMap<>();
        this.name = name;
    }

    /**
     * Registers a source under its own name, replacing an existing source at that key.
     *
     * @param source source to register
     */
    public void registerSource(Source<?, R> source) {
        sources.put(source.name(), source);
    }

    /**
     * Checks whether the named source has been registered.
     *
     * @param name source key
     * @return whether the key is present
     */
    public boolean hasSource(String name) {
        return sources.containsKey(name);
    }

    /**
     * Looks up the registered source object.
     *
     * @param name source key
     * @return the source registered under the key, or {@code null} if absent
     */
    public Source<?, R> getSource(String name) {
        return sources.get(name);
    }

    /**
     * Invokes the first source whose input predicate accepts the identifier, returning its result even when empty.
     * The manager traverses its registry’s values, so overlapping predicates have no insertion-order priority.
     *
     * @param sourceIdentifier identifier presented to each source
     * @return the selected source’s optional resource
     * @throws IllegalArgumentException if no source accepts the identifier
     * @throws Exception if a derived manager reports a read failure
     */
    @SuppressWarnings("unchecked")
    public Optional<R> load(Object sourceIdentifier) throws Exception {
        for (Source<?, R> source : sources.values()) {
            if (source.isValidInput(sourceIdentifier)) {
                return ((Source<Object, R>)source).getInput(sourceIdentifier);
            }
        }
        throw new IllegalArgumentException("No source found for identifier: " + sourceIdentifier);
    }
}

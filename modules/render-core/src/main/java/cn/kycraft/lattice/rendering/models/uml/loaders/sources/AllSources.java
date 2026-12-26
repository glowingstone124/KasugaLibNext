package cn.kycraft.lattice.rendering.models.uml.loaders.sources;

import lombok.Getter;

import java.util.HashMap;
import java.util.function.Function;

/**
 * A registry of source types by type name and source managers by manager name. Sources are registered inside a manager.
 */
@Getter
public class AllSources {

    /**
     * Live type-name registry.
     */
    private final HashMap<String, SourceType> sourceTypes;
    /**
     * Live manager-name registry.
     */
    private final HashMap<String, SourceManager<?>> sourceManagers;

    /**
     * Creates empty type and manager registries.
     */
    public AllSources() {
        this.sourceTypes = new HashMap<>();
        this.sourceManagers = new HashMap<>();
    }

    /**
     * Registers the type under its text name, replacing the previous entry for that name.
     *
     * @param type source category to register
     */
    public void registerSourceType(SourceType type) {
        sourceTypes.put(type.getType(), type);
    }

    /**
     * Tests whether a type name has been registered.
     *
     * @param type source-type name
     * @return whether the type key is present
     */
    public boolean hasSourceType(String type) {
        return sourceTypes.containsKey(type);
    }

    /**
     * Builds a manager with the registered type and indexes it by the resulting manager’s own name.
     *
     * @param type registered source-type name
     * @param managerConstructor factory receiving the registered category object
     * @throws IllegalArgumentException if the type name is absent
     */
    public void registerSourceManager(String type, Function<SourceType, SourceManager<?>> managerConstructor) {
        SourceType sourceType = sourceTypes.get(type);
        if (sourceType == null) {
            throw new IllegalArgumentException("Source type '" + type + "' is not registered.");
        }
        SourceManager<?> manager = managerConstructor.apply(sourceType);
        sourceManagers.put(manager.getName(), manager);
    }

    /**
     * Checks the manager-name registry.
     *
     * @param type manager name used as the lookup key
     * @return whether a manager is registered under that name
     */
    public boolean hasSourceManager(String type) {
        return sourceManagers.containsKey(type);
    }

    /**
     * Looks up a manager by its own name.
     *
     * @param type manager name used as the lookup key
     * @return the registered manager, or {@code null} when absent
     */
    public SourceManager<?> getSourceManager(String type) {
        return sourceManagers.get(type);
    }

    /**
     * Registers a source under its own name inside an existing manager.
     *
     * @param <T> resource value type expected by the selected manager
     * @param managerName registered manager name
     * @param source source to install
     * @throws IllegalArgumentException if the manager name is absent
     */
    public <T> void registerSource(String managerName, Source<?, T> source) {
        SourceManager<T> manager = (SourceManager<T>) sourceManagers.get(managerName);
        if (manager == null) {
            throw new IllegalArgumentException("Source manager '" + managerName + "' is not registered.");
        }
        manager.registerSource(source);
    }

    /**
     * Checks the source-name registry of a particular manager.
     *
     * @param managerName registered manager name
     * @param sourceName source key in the manager
     * @return whether that key is present
     * @throws IllegalArgumentException if the manager name is absent
     */
    public boolean hasSource(String managerName, String sourceName) {
        SourceManager<?> manager = sourceManagers.get(managerName);
        if (manager == null) {
            throw new IllegalArgumentException("Source manager '" + managerName + "' is not registered.");
        }
        return manager.hasSource(sourceName);
    }

    /**
     * Returns the source object stored under a name in the requested manager.
     *
     * @param managerName registered manager name
     * @param sourceName source key in the manager
     * @return registered source, or {@code null} if that manager has no such source
     * @throws IllegalArgumentException if the manager name is absent
     */
    public Source getSource(String managerName, String sourceName) {
        SourceManager<?> manager = sourceManagers.get(managerName);
        if (manager == null) {
            throw new IllegalArgumentException("Source manager '" + managerName + "' is not registered.");
        }
        return manager.getSource(sourceName);
    }
}

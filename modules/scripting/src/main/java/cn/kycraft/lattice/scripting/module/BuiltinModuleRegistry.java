package cn.kycraft.lattice.scripting.module;

import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.scripting.ScriptEngine;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Registry of singleton script modules and per-engine module factories. */
@Context()
public class BuiltinModuleRegistry {

    private final Map<String, Supplier<Object>> modules = new HashMap<>();
    private final Map<String, ScriptModuleFactory<?>> moduleFactories = new HashMap<>();

    /** Creates an empty module registry. */
    public BuiltinModuleRegistry() {
    }

    /**
     * Registers a singleton module supplier by name.
     *
     * @param moduleName module name
     * @param supplier supplier that creates the module instance
     */
    public void register(String moduleName, Supplier<Object> supplier) {
        modules.put(moduleName, supplier);
    }

    /**
     * Registers a factory that creates one module instance for each script engine.
     *
     * @param factory module factory
     * @param <M> module type
     */
    public <M extends ScriptModule> void registerFactory(ScriptModuleFactory<M> factory) {
        moduleFactories.put(factory.name(), factory);
    }

    /**
     * Resolves and creates a singleton module by name.
     *
     * @param moduleName module name
     * @return module instance, or {@code null} when absent
     */
    public Object resolve(String moduleName) {
        Supplier<Object> supplier = modules.get(moduleName);
        return supplier != null ? supplier.get() : null;
    }

    /**
     * Creates all registered per-engine modules for the supplied engine.
     *
     * @param engine script engine receiving the modules
     * @return modules keyed by factory name
     */
    public Map<String, ScriptModule> createModules(ScriptEngine engine) {
        Map<String, ScriptModule> result = new HashMap<>();
        for (Map.Entry<String, ScriptModuleFactory<?>> entry : moduleFactories.entrySet()) {
            result.put(entry.getKey(), entry.getValue().create(engine));
        }
        return result;
    }

    /**
     * Returns whether a singleton module has been registered under the name.
     *
     * @param moduleName module name
     * @return whether a singleton supplier exists
     */
    public boolean has(String moduleName) {
        return modules.containsKey(moduleName);
    }

    /**
     * Returns whether a module factory has been registered under the name.
     *
     * @param moduleName module name
     * @return whether a factory exists
     */
    public boolean hasFactory(String moduleName) {
        return moduleFactories.containsKey(moduleName);
    }

    /**
     * Returns the names of all singleton modules.
     *
     * @return immutable singleton module names
     */
    public Set<String> names() {
        return Set.copyOf(modules.keySet());
    }

    /**
     * Returns the names of all per-engine module factories.
     *
     * @return immutable factory names
     */
    public Set<String> factoryNames() {
        return Set.copyOf(moduleFactories.keySet());
    }

    /** Removes all singleton modules and module factories. */
    public void clear() {
        modules.clear();
        moduleFactories.clear();
    }
}

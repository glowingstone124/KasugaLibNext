package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.scripting.ScriptEngine;

/**
 * Factory for one script module type.
 *
 * @param <M> module type created by this factory
 */
public interface ScriptModuleFactory<M extends ScriptModule> {
    /**
     * Returns the module name used during registration.
     *
     * @return the module name
     */
    String name();
    /**
     * Creates a module for an engine instance.
     *
     * @param engine the owning script engine
     * @return the new module
     */
    M create(ScriptEngine engine);
}

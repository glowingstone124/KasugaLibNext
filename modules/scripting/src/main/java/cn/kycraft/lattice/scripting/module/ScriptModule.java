package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.Tickable;

/** Lifecycle contract for a script engine module. */
public interface ScriptModule extends Tickable {
    /**
     * Initializes the module before it begins receiving ticks.
     *
     * @throws ScriptException if module initialization fails
     */
    void init() throws ScriptException;

    /** Releases resources owned by the module. */
    void close();
}

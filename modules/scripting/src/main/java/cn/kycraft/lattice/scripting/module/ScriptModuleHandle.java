package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import java.util.Set;

/** Retained handle for a loaded script module and its exports. */
public interface ScriptModuleHandle {

    /**
     * Returns one named export.
     *
     * @param name export name
     * @return export value, or {@code null} when absent
     */
    ScriptValue getExport(String name);

    /**
     * Returns all names exported by the module.
     *
     * @return immutable export name set
     */
    Set<String> getExportNames();

    /**
     * Returns the engine type that loaded the module.
     *
     * @return engine type descriptor
     */
    ScriptEngineType<?> getEngine();

    /**
     * Returns the module source path.
     *
     * @return source path
     */
    String getSourcePath();
}

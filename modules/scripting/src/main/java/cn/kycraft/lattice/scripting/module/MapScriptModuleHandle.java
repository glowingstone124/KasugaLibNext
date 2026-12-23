package cn.kycraft.lattice.scripting.module;

import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * A {@link ScriptModuleHandle} backed by a plain export map.
 *
 * <p>Language-neutral: any engine that can produce a name-to-value map for a loaded script can
 * reuse this instead of writing its own handle. Engines whose native module object already
 * exposes named exports may keep a dedicated handle instead.
 */
public class MapScriptModuleHandle implements ScriptModuleHandle {

    private final Map<String, ScriptValue> exports;
    private final String sourcePath;
    private final ScriptEngineType<?> engine;

    /**
     * Creates a module handle backed by an export map.
     *
     * @param exports module exports
     * @param sourcePath module source path
     * @param engine engine type that loaded the module
     */
    public MapScriptModuleHandle(Map<String, ScriptValue> exports, String sourcePath, ScriptEngineType<?> engine) {
        this.exports = new HashMap<>(exports);
        this.sourcePath = sourcePath;
        this.engine = engine;
    }

    @Override
    public ScriptValue getExport(String name) {
        return exports.get(name);
    }

    @Override
    public Set<String> getExportNames() {
        return Set.copyOf(exports.keySet());
    }

    @Override
    public ScriptEngineType<?> getEngine() {
        return engine;
    }

    @Override
    public String getSourcePath() {
        return sourcePath;
    }
}

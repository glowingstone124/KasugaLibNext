package cn.kycraft.lattice.scripting;

import jakarta.annotation.Nullable;
import cn.kycraft.lattice.scripting.feature.EngineFeature;
import cn.kycraft.lattice.scripting.feature.EngineFeatureType;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import cn.kycraft.lattice.scripting.module.ResolvedScript;
import cn.kycraft.lattice.scripting.module.ScriptModuleHandle;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import java.io.InputStream;
import java.util.Map;

/**
 * Engine abstraction used by script packages and the game scripting layer.
 *
 * <p>An engine instance is confined to one {@link cn.kycraft.lattice.scripting.discovery.ScriptThread}
 * and is closed with that thread. Hosts load packages through module handles, execute entry
 * scripts and dispatch ticks; backend-specific features are exposed through
 * {@link EngineFeature} without leaking engine types into package discovery.</p>
 */
public interface ScriptEngine {
    /**
     * Installs a package registry used to scope module resolution.
     *
     * @param packages package registry to use
     * @throws UnsupportedOperationException when this engine does not support package scopes
     */
    default void usePackageRegistry(cn.kycraft.lattice.scripting.module.PackageRegistry packages) {
        throw new UnsupportedOperationException("Engine does not support isolated package scopes");
    }

    /**
     * Returns the engine's security capability declaration.
     *
     * @return security capabilities, or the unverified default
     */
    default cn.kycraft.lattice.scripting.resource.ScriptSafetyCapabilities safetyCapabilities() {
        return cn.kycraft.lattice.scripting.resource.ScriptSafetyCapabilities.UNVERIFIED;
    }
    /**
     * Initializes the engine for a console surface.
     *
     * @param console console surface used by the engine
     * @throws ScriptException if initialization fails
     */
    void init(ScriptConsole console) throws ScriptException;

    /**
     * Installs backend feature implementations such as module resolution or host bindings.
     *
     * @param features feature implementations keyed by feature type
     */
    void setFeatures(Map<EngineFeatureType<?>, EngineFeature> features);

    /**
     * Returns a feature implementation, or {@code null} when unsupported.
     *
     * @param type requested feature type
     * @param <F> feature type
     * @return installed feature, or {@code null} when unsupported
     */
    @Nullable
    <F extends EngineFeature> F getFeature(EngineFeatureType<F> type);

    /**
     * Converts a Java value into the engine's value wrapper.
     *
     * @param object Java value to wrap
     * @return script value wrapper
     * @throws ScriptException if the value cannot be represented
     */
    ScriptValue createValue(Object object) throws ScriptException;

    /**
     * Returns the engine type descriptor.
     *
     * @return engine type descriptor
     */
    ScriptEngineType<?> getType();

    /**
     * Loads a resolved script module and returns a handle that can be retained by hosts.
     *
     * @param script resolved script to load
     * @return loaded module handle
     * @throws ScriptException if loading fails
     */
    ScriptModuleHandle loadModule(ResolvedScript script) throws ScriptException;

    /**
     * Returns a previously loaded module by source path.
     *
     * @param sourcePath module source path
     * @return loaded module handle, or {@code null} when absent
     */
    @Nullable
    ScriptModuleHandle getLoadedModule(String sourcePath);

    /**
     * Returns a previously loaded module by resolved script.
     *
     * @param script resolved script to look up
     * @return loaded module handle, or {@code null} when absent
     */
    @Nullable
    default ScriptModuleHandle getLoadedModule(ResolvedScript script) {
        return getLoadedModule(script.filePath());
    }

    /**
     * Executes an entry script by name.
     *
     * @param entryName entry script name
     * @param source script source stream
     * @throws ScriptException if execution fails
     */
    void executeEntry(String entryName, InputStream source) throws ScriptException;

    /**
     * Execute an entry script with its owning {@link ResolvedPackage} known, so a package-aware require
     * resolver can resolve in-package relative requires ({@code ./utils}) from the entry's first frame.
     * The default delegates to {@link #executeEntry(String, InputStream)} for engines that don't track
     * ownership.
     *
     * @param entryName entry script name
     * @param source script source stream
     * @param owner owning package, or {@code null} when unknown
     * @throws ScriptException if execution fails
     */
    default void executeEntry(String entryName, InputStream source, @Nullable ResolvedPackage owner) throws ScriptException {
        executeEntry(entryName, source);
    }

    /** Advances timers and queued engine work by one script-thread tick. */
    void tick();

    /** Disposes native resources. Called only on the owning script thread. */
    void close();

    /**
     * Registers a global object exposed to scripts.
     *
     * @param name global name
     * @param api object exposed under the name
     */
    default void registerGlobal(String name, Object api) {}

    /**
     * The package that owns {@code sourcePath} — a loaded module's file path or an entry name — or
     * {@code null} when unknown.
     *
     * <p>Engines that track module ownership (so a relative {@code require} from a file can resolve
     * against that file's own package) override this. {@link cn.kycraft.lattice.scripting.module.PackageAwareRequireResolver}
     * uses it to scope relative resolution; an ownerless lookup requires a unique match among named packages of the same engine.
     *
     * @param sourcePath loaded module path or entry name
     * @return owning package, or {@code null} when unknown
     */
    default @Nullable cn.kycraft.lattice.scripting.module.ResolvedPackage getOwningPackage(String sourcePath) {
        return null;
    }
}

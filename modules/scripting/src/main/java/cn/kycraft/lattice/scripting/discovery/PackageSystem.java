package cn.kycraft.lattice.scripting.discovery;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.toml.TomlParser;
import com.mojang.logging.LogUtils;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.Nullable;
import jakarta.inject.Inject;
import cn.kycraft.lattice.core.resource.pack.HierarchicalScopedPackResources;
import cn.kycraft.lattice.core.resource.pack.ScopedPackResources;
import cn.kycraft.lattice.core.vfs.VfsInvalidPathException;
import cn.kycraft.lattice.scripting.ScriptEngineRegistry;
import cn.kycraft.lattice.scripting.ScriptEngineType;
import cn.kycraft.lattice.scripting.module.DuplicatePackageException;
import cn.kycraft.lattice.scripting.module.PackageRegistry;
import cn.kycraft.lattice.scripting.module.ResolvedPackage;
import lombok.Getter;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.InputStreamReader;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Discovers script packages from scoped resources and resolves their engines. */
@Context()
public class PackageSystem {

    private static final Logger LOGGER = LogUtils.getLogger();

    @Inject()
    ScriptEngineRegistry engineRegistry;

    @Inject()
    PackageRegistry packageRegistry;

    /** Package discovery errors collected during the current scan. */
    protected final List<PackageLoadingError> loadingErrors = new ArrayList<>();

    /** Engine loading errors grouped by engine name. */
    @Getter
    protected final Map<String, List<Throwable>> engineErrors = new ConcurrentHashMap<>();

    /** Parser for package metadata files. */
    protected final TomlParser scriptInfoParser = new TomlParser();

    /** Names of engines requested by packages but unavailable at scan time. */
    protected final Set<String> engineMissing = new HashSet<>();

    /** Creates a package discovery service. */
    public PackageSystem() {
    }

    /** Clears scan errors and missing-engine state before a new scan. */
    public void init() {
        synchronized (loadingErrors) { loadingErrors.clear(); }
        engineErrors.clear();
        synchronized (engineMissing) { engineMissing.clear(); }
    }

    /**
     * Returns whether the current scan has loading errors.
     *
     * @return whether at least one package-loading error has been collected
     */
    public boolean hasLoadingErrors() {
        synchronized (loadingErrors) {
            return !loadingErrors.isEmpty();
        }
    }

    /**
     * Returns an immutable snapshot of current loading errors.
     *
     * @return the current loading errors
     */
    public List<PackageLoadingError> getLoadingErrors() {
        synchronized (loadingErrors) {
            return List.copyOf(loadingErrors);
        }
    }

    /**
     * Adds a package loading error to the current scan.
     *
     * @param error package loading error
     */
    public void addLoadingError(PackageLoadingError error) {
        synchronized (loadingErrors) {
            loadingErrors.add(error);
        }
    }

    /**
     * Reads package metadata from a scoped resource root.
     *
     * @param spr scoped resources to inspect
     * @param packRelativeRoot package root relative to the resource pack
     * @return package metadata, or {@code null} when no package descriptor exists
     * @throws PackageLoadingError when the descriptor cannot be read
     */
    @Nullable
    public PackageInfo readPackageInfo(ScopedPackResources spr, String packRelativeRoot) {
        if (!spr.exists(packRelativeRoot, "package.toml"))
            return null;
        CommentedConfig config;
        try (var input = spr.open(packRelativeRoot, "package.toml");
             var reader = new InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8)) {
            // Managed resource generations can prepare independently from the legacy runtime scan.
            config = new TomlParser().parse(reader);
        } catch (IOException e) {
            throw new PackageLoadingError(e);
        }

        return new PackageInfo(
                config.get("name"),
                config.get("engine"),
                config.get("description"),
                config.get("version"),
                config.get("main"),
                formatEngineObj(config.get("workspaces")),
                new PackageInfo.EntryConfig(
                        formatEngineObj(config.get("entry.server")),
                        formatEngineObj(config.get("entry.client")),
                        formatEngineObj(config.get("entry.common")),
                        formatEngineObj(config.get("entry.register"))
                )
        );
    }

    /**
     * Scans the default package registry for packages in a resource pack.
     *
     * @param packResource resource pack to scan
     * @return resolved packages
     */
    public List<ResolvedPackage> scan(ScopedPackResources packResource) {
        return scan(packResource, packageRegistry);
    }

    /**
     * Scans a resource pack and registers packages in the supplied registry.
     *
     * @param packResource resource pack to scan
     * @param packages registry receiving discovered packages
     * @return resolved packages
     */
    public List<ResolvedPackage> scan(ScopedPackResources packResource, PackageRegistry packages) {
        List<ResolvedPackage> result = new ArrayList<>();

        ResolvedPackage rootPkg = tryResolve(packResource, "scripts", packages);
        if (rootPkg == null) return result;
        result.add(rootPkg);

        for (String workspaceGlob : rootPkg.info().workspaces()) {
            List<ResolvedPackage> subPackages = scanWorkspace(packResource, "scripts", workspaceGlob, packages);
            result.addAll(subPackages);
        }

        return result;
    }

    private List<ResolvedPackage> scanWorkspace(ScopedPackResources packResource, String prefix, String workspaceGlob,
                                               PackageRegistry packages) {
        List<ResolvedPackage> result = new ArrayList<>();

        if (!(packResource instanceof HierarchicalScopedPackResources hierarchical)) {
            return result;
        }

        String globPattern = workspaceGlob.endsWith("/*")
            ? workspaceGlob.substring(0, workspaceGlob.length() - 2)
            : workspaceGlob;

        try {
            globPattern = ScopedPackResources.toLogicalPath(globPattern).asString();
        } catch (VfsInvalidPathException e) {
            addLoadingError(new PackageLoadingError(e));
            return result;
        }

        try {
            List<String> entries = hierarchical.list(prefix, globPattern);
            for (String entry : entries) {
                String subPath = globPattern.isEmpty() ? entry : globPattern + "/" + entry;
                if (!hierarchical.isDirectory(prefix, subPath)) continue;

                ResolvedPackage subPkg = tryResolve(packResource, prefix + "/" + subPath, packages);
                if (subPkg != null) {
                    result.add(subPkg);
                }
            }
        } catch (IOException e) {
            addLoadingError(new PackageLoadingError(e));
        }

        return result;
    }

    @Nullable
    private ResolvedPackage tryResolve(ScopedPackResources packResource, String packRelativeRoot, PackageRegistry packages) {
        PackageInfo info = readPackageInfo(packResource, packRelativeRoot);
        if (info == null) return null;

        LOGGER.info("[PackageSystem] Resolving package at '{}': name={}, engine={}", packRelativeRoot, info.name(), info.engine());

        ScriptEngineType<?> engine = resolveEngine(info.engine());
        if (engine == null) {
            if (info.engine() == null && !info.entry().register().isEmpty()) {
                addLoadingError(new PackageLoadingError(new IllegalArgumentException(
                        "Missing engine for content package at " + packResource.getName() + "/" + packRelativeRoot)));
            }
            LOGGER.warn("[PackageSystem] Engine '{}' not available for package at '{}'", info.engine(), packRelativeRoot);
            return null;
        }

        ResolvedPackage pkg = new ResolvedPackage(info, packResource, packRelativeRoot, engine);
        try {
            packages.register(pkg);
        } catch (DuplicatePackageException e) {
            addLoadingError(new PackageLoadingError(e));
            return null;
        }
        LOGGER.info("[PackageSystem] Resolved package '{}' at '{}'", info.name(), packRelativeRoot);
        return pkg;
    }

    @Nullable
    private ScriptEngineType<?> resolveEngine(@Nullable String engineName) {
        if (engineName == null) return null;
        ScriptEngineType<?> type = engineRegistry.resolve(engineName, true);
        if (type == null) {
            synchronized (engineMissing) { engineMissing.add(engineName); }
        } else if (!type.loadingIssues.isEmpty()) {
            engineErrors.put(engineName, List.copyOf(type.loadingIssues));
            synchronized (engineMissing) { engineMissing.add(engineName); }
            return null;
        }
        return type;
    }

    /**
     * Returns names of engines requested by packages but unavailable during scanning.
     *
     * @return immutable missing-engine names
     */
    public Set<String> getMissingEngines() {
        synchronized (engineMissing) {
            return Set.copyOf(engineMissing);
        }
    }

    /**
     * Normalizes a metadata value into a list of engine names.
     *
     * @param origin metadata value
     * @return normalized engine names
     */
    protected static List<String> formatEngineObj(Object origin) {
        if(origin == null)
            return List.of();
        if(origin instanceof String str)
            return List.of(str);
        if(origin instanceof Collection<?> coll) {
            return coll.stream().map(PackageSystem::formatEngineObj).flatMap(Collection::stream).toList();
        }
        return List.of(origin.toString());
    }
}

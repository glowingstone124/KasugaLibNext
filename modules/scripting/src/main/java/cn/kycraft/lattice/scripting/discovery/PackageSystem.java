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

/**
 * Discovers script packages in a scoped resource pack and records scan diagnostics.
 *
 * <p>A scan starts at {@code scripts/package.toml}. A resolved root can declare workspace
 * directories, whose packages are registered in the same registry as the root.</p>
 */
@Context()
public class PackageSystem {

    private static final Logger LOGGER = LogUtils.getLogger();

    @Inject()
    ScriptEngineRegistry engineRegistry;

    @Inject()
    PackageRegistry packageRegistry;

    protected final List<PackageLoadingError> loadingErrors = new ArrayList<>();

    @Getter
    protected final Map<String, List<Throwable>> engineErrors = new ConcurrentHashMap<>();

    protected final TomlParser scriptInfoParser = new TomlParser();

    protected final Set<String> engineMissing = new HashSet<>();


    /** Clears accumulated package and engine diagnostics before a new discovery pass. */
    public void init() {
        synchronized (loadingErrors) { loadingErrors.clear(); }
        engineErrors.clear();
        synchronized (engineMissing) { engineMissing.clear(); }
    }

    /**
     * Checks whether package diagnostics have been recorded.
     *
     * @return whether the package error list is nonempty
     */
    public boolean hasLoadingErrors() {
        synchronized (loadingErrors) {
            return !loadingErrors.isEmpty();
        }
    }

    /**
     * Returns a snapshot of the package diagnostics in recording order.
     *
     * @return an unmodifiable copy of the current package error list
     */
    public List<PackageLoadingError> getLoadingErrors() {
        synchronized (loadingErrors) {
            return List.copyOf(loadingErrors);
        }
    }

    /**
     * Appends a package diagnostic to the current pass.
     *
     * @param error package error to record
     */
    public void addLoadingError(PackageLoadingError error) {
        synchronized (loadingErrors) {
            loadingErrors.add(error);
        }
    }

    /**
     * Reads the UTF-8 {@code package.toml} manifest at a pack-relative directory.
     * Entry and workspace values are normalized to lists in manifest order.
     *
     * @param spr resource pack that supplies the manifest
     * @param packRelativeRoot package directory inside the pack
     * @return parsed metadata, or {@code null} if the manifest is absent
     * @throws PackageLoadingError if opening or reading the manifest fails with an I/O error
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
     * Discovers packages and registers them in this system's configured registry.
     *
     * @param packResource resource pack to scan
     * @return successfully registered packages, in discovery order
     */
    public List<ResolvedPackage> scan(ScopedPackResources packResource) {
        return scan(packResource, packageRegistry);
    }

    /**
     * Registers the root package and then its workspace packages in the supplied registry.
     * Workspace discovery uses the directory listing of hierarchical packs. Missing engines
     * and duplicate registrations are recorded in the corresponding diagnostics.
     *
     * @param packResource resource pack to scan
     * @param packages registry to receive the packages
     * @return successfully registered packages, with the root first, or an empty list if
     *         the root is absent or cannot be resolved and registered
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
     * Returns the names requested by packages whose engines were unavailable.
     * This includes registered engines with loading issues.
     *
     * @return an unmodifiable snapshot of unavailable engine names
     */
    public Set<String> getMissingEngines() {
        synchronized (engineMissing) {
            return Set.copyOf(engineMissing);
        }
    }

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

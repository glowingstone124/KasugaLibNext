package cn.kycraft.lattice.scripting.module;

import io.micronaut.context.annotation.Context;

import java.util.HashMap;
import java.util.Map;

/**
 * Registry of resolved script packages keyed by their declared names.
 * Operations synchronize access to this registry's name map.
 */
@Context()
public class PackageRegistry {

    private final Map<String, ResolvedPackage> packages = new HashMap<>();

    /**
     * Registers a named package while preserving the first package registered under that name.
     * Packages with missing or blank names are skipped.
     *
     * @param pkg resolved package to register
     * @throws DuplicatePackageException if its name is already registered
     */
    public synchronized void register(ResolvedPackage pkg) {
        String name = pkg.info().name();
        if (name == null || name.isBlank()) return;
        if (packages.containsKey(name)) {
            throw new DuplicatePackageException(name, packages.get(name).packResources().getName());
        }
        packages.put(name, pkg);
    }

    /**
     * Looks up a package by its exact declared name.
     *
     * @param packageName declared package name to look up
     * @return the resolved package, or {@code null} if the name is absent
     */
    public synchronized ResolvedPackage lookup(String packageName) {
        return packages.get(packageName);
    }

    /**
     * Returns a snapshot of the currently registered packages.
     *
     * @return an unmodifiable map from declared package names to resolved packages
     */
    public synchronized Map<String, ResolvedPackage> all() {
        return Map.copyOf(packages);
    }

    /** Removes all names from this registry without closing the packages or their resources. */
    public synchronized void clear() {
        packages.clear();
    }
}

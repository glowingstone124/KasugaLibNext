package cn.kycraft.lattice.scripting.module;

import io.micronaut.context.annotation.Context;

import java.util.HashMap;
import java.util.Map;

/** Registry of discovered script packages keyed by package name. */
@Context()
public class PackageRegistry {

    private final Map<String, ResolvedPackage> packages = new HashMap<>();

    /** Creates an empty package registry. */
    public PackageRegistry() {
    }

    /**
     * Registers a package when it has a non-blank name.
     *
     * @param pkg the resolved package to register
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
     * Looks up a package by name.
     *
     * @param packageName the package name
     * @return the registered package, or {@code null} when absent
     */
    public synchronized ResolvedPackage lookup(String packageName) {
        return packages.get(packageName);
    }

    /**
     * Returns an immutable snapshot of all registered packages.
     *
     * @return the package map keyed by package name
     */
    public synchronized Map<String, ResolvedPackage> all() {
        return Map.copyOf(packages);
    }

    /** Removes all registered packages. */
    public synchronized void clear() {
        packages.clear();
    }
}

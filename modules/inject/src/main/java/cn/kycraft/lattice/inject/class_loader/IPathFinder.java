package cn.kycraft.lattice.inject.class_loader;

import java.nio.file.Path;

/** Resolves a resource name to a file path owned by a mod. */
@FunctionalInterface
public interface IPathFinder {
    /**
     * Finds a resource path.
     *
     * @param path resource name
     * @return resolved path
     */
    public Path find(String path);
}

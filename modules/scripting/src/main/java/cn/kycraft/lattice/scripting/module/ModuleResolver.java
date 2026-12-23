package cn.kycraft.lattice.scripting.module;

import jakarta.annotation.Nullable;

import java.util.List;

/** Resolves a package-relative module path for one script engine format. */
public interface ModuleResolver {

    /**
     * Locates the package entry or module at relative path segments.
     *
     * @param pkg package whose resources are searched
     * @param relativeSegments normalized path segments
     * @return resolved script, or {@code null} when absent
     */
    @Nullable
    ResolvedScript locateScript(ResolvedPackage pkg, List<String> relativeSegments);

    /**
     * Returns the source extension handled by this resolver.
     *
     * @return source extension
     */
    String getExtension();
}

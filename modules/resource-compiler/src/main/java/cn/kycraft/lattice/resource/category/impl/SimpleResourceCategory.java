package cn.kycraft.lattice.resource.category.impl;

import cn.kycraft.lattice.resource.category.ResourceCategory;
import cn.kycraft.lattice.resource.model.SourceResource;
import cn.kycraft.lattice.resource.transformer.Transformer;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.TreeSet;
import java.util.function.BiFunction;

/** Resource category backed by a target-path resolver and ordered transformers. */
public class SimpleResourceCategory implements ResourceCategory {

    private final String folderName;
    private final BiFunction<String, Path, Path> targetResolver;
    private final TreeSet<Transformer> transformers;

    /**
     * Creates a category with its target resolver and optional transformers.
     *
     * @param folderName module folder name
     * @param targetResolver resolves namespace and relative path to an output path
     * @param transformers transformations applied in priority order
     */
    public SimpleResourceCategory(String folderName,
                                   BiFunction<String, Path, Path> targetResolver,
                                   Transformer... transformers) {
        this.folderName = folderName;
        this.targetResolver = targetResolver;
        this.transformers = new TreeSet<>(Arrays.asList(transformers));
    }

    /** Returns the module folder name. */
    @Override
    public String getFolderName() {
        return folderName;
    }

    /** Resolves a source resource through the configured namespace-aware function. */
    @Override
    public Path getResourceTargetPath(SourceResource source) {
        return targetResolver.apply(source.namespace(), source.relativePath());
    }

    /** Returns a copy of the configured transformer set. */
    @Override
    public TreeSet<Transformer> getTransformers() {
        return new TreeSet<>(transformers);
    }
}

package cn.kycraft.lattice.resource.category;

import cn.kycraft.lattice.resource.model.SourceResource;
import cn.kycraft.lattice.resource.transformer.Transformer;

import java.nio.file.Path;
import java.util.TreeSet;

/** Maps module resources to output paths and declares their transformation pipeline. */
public interface ResourceCategory {

    /**
     * Returns the module folder name assigned to this category.
     *
     * @return module folder name
     */
    String getFolderName();

    /**
     * Resolves a source resource to its path inside the compiled resource pack.
     *
     * @param source source resource to resolve
     * @return compiled target path
     */
    Path getResourceTargetPath(SourceResource source);

    /**
     * Returns transformers ordered by priority.
     *
     * @return transformers in execution order
     */
    TreeSet<Transformer> getTransformers();
}

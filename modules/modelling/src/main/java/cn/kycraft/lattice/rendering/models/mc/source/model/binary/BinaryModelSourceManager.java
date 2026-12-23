package cn.kycraft.lattice.rendering.models.mc.source.model.binary;

import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;

/** Source manager for binary model resources. */
public final class BinaryModelSourceManager extends SourceManager<byte[]> {
    /**
     * Creates a binary model source manager.
     *
     * @param name source manager name
     */
    public BinaryModelSourceManager(String name) { super(Constants.MODEL_TYPE, name); }
}

package cn.kycraft.lattice.rendering.models.mc.source.model.binary;

import cn.kycraft.lattice.rendering.models.uml.loaders.sources.Source;

/**
 * Source adapter for model formats whose input is a byte array.
 *
 * @param <T> source identifier type
 */
public abstract class BinaryModelSource<T> implements Source<T, byte[]> {
    private final String name;
    /**
     * Creates a binary model source with a registry name.
     *
     * @param name source registry name
     */
    protected BinaryModelSource(String name) { this.name = name; }
    /** @return source registry name */
    @Override public String name() { return name; }
    /** @return byte-array input type */
    @Override public Class<byte[]> getOutputType() { return byte[].class; }
}

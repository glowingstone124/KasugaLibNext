package cn.kycraft.lattice.rendering.models.mc.source.texture;

import cn.kycraft.lattice.rendering.models.uml.loaders.sources.Source;
import net.minecraft.resources.ResourceLocation;

import java.io.InputStream;

/**
 * Source adapter that exposes texture data as an input stream.
 *
 * @param <T> source identifier type
 */
public abstract class TextureSource<T> implements Source<T, InputStream> {

    private final String name;

    /**
     * Creates a texture source with a registry name.
     *
     * @param name source registry name
     */
    public TextureSource(String name) {
        this.name = name;
    }

    /** @return source registry name */
    public String name() {
        return name;
    }

    /** @return input stream output type */
    public Class<InputStream> getOutputType() {
        return InputStream.class;
    }

    /**
     * Converts a source identifier to a resource location.
     *
     * @param sourceIdentifier source-specific texture identifier
     * @return resource location used by the texture pipeline
     */
    public abstract ResourceLocation toRL(T sourceIdentifier);
}

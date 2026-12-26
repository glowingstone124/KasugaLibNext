package cn.kycraft.lattice.rendering.models.uml.structure.material;

import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import lombok.Getter;
import lombok.Setter;

/**
 * Describes a model texture by identifier, dimensions and a replaceable format-specific payload. Texture instances may be shared by materials and sprites.
 */
@Getter
public class Texture {

    /**
     * Identifier used by {@link Material#hookTextures()} when indexing a texture for name-based lookup.
     */
    private final String id;

    /**
     * Texture width and height as supplied by the loader.
     */
    private final float width, height;

    /**
     * Format-specific payload. The generated accessor and mutator share the reference with callers.
     */
    @Setter
    private TextureData data;

    /**
     * Stores the supplied identifier and dimensions along with the initial payload.
     *
     * @param id identifier used by name-based material lookups
     * @param textureWidth width reported by the model loader
     * @param textureHeight height reported by the model loader
     * @param data initial format-specific payload, optionally {@code null}
     */
    public Texture(String id, float textureWidth, float textureHeight, TextureData data) {
        this.data = data;
        this.id = id;
        this.width = textureWidth;
        this.height = textureHeight;
    }
}

package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data;

import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import net.minecraft.client.resources.model.Material;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * A model texture whose Minecraft material is resolved lazily. The identifier, dimensions and
 * format-specific texture data can be read without resolving the material.
 */
public class MCTexture extends Texture {

    private final Supplier<Material> materialSupplier;
    private Material material;

    /**
     * Retains the material supplier without invoking it and passes the supplied texture metadata
     * to the underlying model texture.
     *
     * @param id model texture identifier
     * @param materialSupplier source of the material on first successful access
     * @param textureWidth horizontal texture span reported by the model loader
     * @param textureHeight vertical texture span reported by the model loader
     * @param data format-specific atlas and UV metadata
     */
    public MCTexture(String id, Supplier<Material> materialSupplier,
                     float textureWidth,
                     float textureHeight,
                     MCTextureData data) {
        super(id, textureWidth, textureHeight, data);
        this.materialSupplier = materialSupplier;
        this.material = null;
    }

    /**
     * Resolves the material on demand and retains the first non-null result for later reads.
     * If the supplier throws or yields null, no material is cached and a later read tries again.
     *
     * @return the cached Minecraft material
     * @throws NullPointerException if the supplier is null or returns null
     */
    public Material getMaterial() {
        if (material != null) return material;
        material = materialSupplier.get();
        Objects.requireNonNull(material);
        return material;
    }
}

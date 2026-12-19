package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data;

import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import net.minecraft.client.resources.model.Material;

import java.util.Objects;
import java.util.function.Supplier;

/** A model texture with a lazily resolved Minecraft material and atlas sprite data. */
public class MCTexture extends Texture {

    private final Supplier<Material> materialSupplier;
    private Material material;

    /**
     * Creates a model texture without resolving its Minecraft material.
     *
     * @param id model texture identifier
     * @param materialSupplier source of the Minecraft material; the first non-null result is cached
     * @param textureWidth horizontal texture span used by the model; for BBModel this is the UV canvas width
     * @param textureHeight vertical texture span used by the model; for BBModel this is the UV canvas height
     * @param data backing atlas key, texture manager and UV scaling flag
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
     * Resolves the material on first access, then returns that same material.
     *
     * @return the cached Minecraft material
     * @throws NullPointerException if the material supplier returns null
     */
    public Material getMaterial() {
        if (material != null) return material;
        material = materialSupplier.get();
        Objects.requireNonNull(material);
        return material;
    }
}

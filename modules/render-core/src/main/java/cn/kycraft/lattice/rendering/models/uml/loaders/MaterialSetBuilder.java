package cn.kycraft.lattice.rendering.models.uml.loaders;

import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.SpriteSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialData;
import lombok.Getter;
import org.apache.logging.log4j.util.TriConsumer;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Collects textures, material data, and deferred sprite definitions for a model loader.
 * Finish each material before calling {@link #endMaterialSet()} to resolve textures and build sprites.
 *
 * @param <TextureIdentifier> identifier type accepted by this loader
 */
public class MaterialSetBuilder<TextureIdentifier> {

    /** The loader used to resolve texture identifiers. */
    @Getter
    private final ModelLoader loader;

    /** The mutable texture lookup used by this builder. */
    @Getter
    private final Map<Object, Texture> textures;

    /** The mutable list of finished materials in construction order. */
    @Getter
    private final List<Material> materials;

    private final List<TextureIdentifier> currentTextureIds;
    private final SpriteSetBuilder<TextureIdentifier> spriteSetBuilder;
    private MaterialData currentMaterialData;
    private final Map<Material, List<TriConsumer<MaterialSetBuilder<TextureIdentifier>, SpriteSetBuilder<TextureIdentifier>, Material>>> spriteBuildingFunctions;
    private final Map<Material, List<TextureIdentifier>> materialTextureIds;
    private final List<TriConsumer<MaterialSetBuilder<TextureIdentifier>, SpriteSetBuilder<TextureIdentifier>, Material>> currentSpriteBuildingFunctions;
    private final Map<Predicate<Object>, TextureIdentifier> fallbacks;
    private final Map<TextureIdentifier, Supplier<Texture>> fallbackSuppliers;

    /** The mutable lookup of finished materials that have a name. */
    @Getter
    private final Map<Object, Material> materialByIds;

    /**
     * Creates a builder backed by the loader that resolves texture IDs.
     *
     * @param loader the source of textures not already registered
     */
    public MaterialSetBuilder(ModelLoader loader) {
        this.loader = loader;
        this.textures = new HashMap<>();
        this.materials = new ArrayList<>();
        this.currentTextureIds = new ArrayList<>();
        this.currentMaterialData = null;
        this.spriteSetBuilder = new SpriteSetBuilder<>(this);
        this.spriteBuildingFunctions = new HashMap<>();
        this.currentSpriteBuildingFunctions = new ArrayList<>();
        this.materialTextureIds = new HashMap<>();
        this.fallbacks = new HashMap<>();
        this.fallbackSuppliers = new HashMap<>();
        this.materialByIds = new HashMap<>();
    }

    /**
     * Registers a fallback rule for an identifier the loader cannot resolve.
     * If multiple predicates match, no precedence is guaranteed.
     *
     * @param predicate rule applied to the unresolved identifier
     * @param identifier texture ID for the fallback
     * @param fallbackSupplier supplier used if the fallback texture ID is not already registered
     * @return this builder
     */
    public MaterialSetBuilder<TextureIdentifier> registerFallback(Predicate<Object> predicate, TextureIdentifier identifier, Supplier<Texture> fallbackSupplier) {
        fallbacks.put(predicate, identifier);
        fallbackSuppliers.put(identifier, fallbackSupplier);
        return this;
    }

    /**
     * Starts collecting texture IDs and material data for the next material.
     * A previous material with pending texture IDs is finished as an unnamed material.
     *
     * @return this builder
     */
    public MaterialSetBuilder<TextureIdentifier> beginMaterial() {
        if (!currentTextureIds.isEmpty()) endMaterial();
        currentTextureIds.clear();
        currentMaterialData = null;
        return this;
    }

    /**
     * Makes a texture available under an ID, replacing an earlier mapping for that ID.
     *
     * @param id the texture lookup key
     * @param texture the supplied texture
     * @return this builder
     */
    public MaterialSetBuilder<TextureIdentifier> registerTexture(Object id, Texture texture) {
        textures.put(id, texture);
        return this;
    }

    /**
     * Appends texture IDs in the collection's iteration order.
     *
     * @param textureIds IDs to associate with the pending material
     * @return this builder
     */
    public MaterialSetBuilder<TextureIdentifier> useTexture(Collection<TextureIdentifier> textureIds) {
        currentTextureIds.addAll(textureIds);
        return this;
    }

    /**
     * Appends one texture ID to the pending material.
     *
     * @param textureId ID to associate with the material
     * @return this builder
     */
    public MaterialSetBuilder<TextureIdentifier> useTexture(TextureIdentifier textureId) {
        currentTextureIds.add(textureId);
        return this;
    }

    /**
     * Replaces the data for the pending material.
     *
     * @param materialData the data to associate when the material is finished
     * @return this builder
     */
    public MaterialSetBuilder<TextureIdentifier> setMaterialData(MaterialData materialData) {
        this.currentMaterialData = materialData;
        return this;
    }

    /**
     * Adds a callback to run for the pending material while finalizing the set.
     * Callbacks for that material are run in the order they were added.
     *
     * @param function receives this builder, the sprite builder, and the finished material
     * @return this builder
     */
    public MaterialSetBuilder<TextureIdentifier> addSpriteBuildingFunc(TriConsumer<MaterialSetBuilder<TextureIdentifier>, SpriteSetBuilder<TextureIdentifier>, Material> function) {
        currentSpriteBuildingFunctions.add(function);
        return this;
    }

    /**
     * Looks up a texture already available in this builder.
     *
     * @param id the texture lookup key
     * @return the stored texture, or {@code null} if none is available
     */
    public Texture getTexture(TextureIdentifier id) {
        return textures.get(id);
    }

    /** Records a sprite set from the sprites accumulated so far, finishing a pending textured sprite first. */
    public void nextFrame() {
        spriteSetBuilder.endSpriteSet();
    }

    /**
     * Finishes the pending material without a lookup name.
     *
     * @return this builder
     */
    public MaterialSetBuilder<TextureIdentifier> endMaterial() {
        return endMaterial(null);
    }

    /**
     * Finishes the pending material and records its texture IDs and callbacks for finalization.
     *
     * @param id optional lookup name; a non-null name replaces its previous mapping
     * @return this builder
     */
    public MaterialSetBuilder<TextureIdentifier> endMaterial(@Nullable Object id) {
        Material material = new Material(new Texture[currentTextureIds.size()], currentMaterialData);
        int i = 0;
        for (TextureIdentifier identifier : currentTextureIds) {
            if (!textures.containsKey(identifier)) continue;
            material.getTextures()[i] = textures.get(identifier);
            i++;
        }
        material.hookTextures();
        materialTextureIds.put(material, new ArrayList<>(currentTextureIds));
        currentTextureIds.clear();
        spriteBuildingFunctions.put(material, new ArrayList<>(currentSpriteBuildingFunctions));
        currentSpriteBuildingFunctions.clear();
        currentMaterialData = null;
        materials.add(material);
        if (id != null) {
            materialByIds.put(id, material);
        }
        return this;
    }

    /**
     * Looks up a material previously finished with a name in this builder.
     *
     * @param id the material name
     * @return the named material, or {@code null} if none is recorded
     */
    public Material getNamedMaterial(Object id) {
        return materialByIds.get(id);
    }

    /**
     * Resolves textures and runs sprite callbacks for finished materials, then clears the collected data.
     * Finish pending materials with {@link #endMaterial()} before calling this method.
     *
     * @return the assembled material set
     */
    public MaterialSet endMaterialSet() {
        fallbackSuppliers.forEach((k, v) -> {
            if (textures.containsKey(k)) return;
            textures.put(k, v.get());
        });
        for (Material mat : materials) {
            List<TextureIdentifier> textureIds = materialTextureIds.get(mat);
            List<TriConsumer<MaterialSetBuilder<TextureIdentifier>, SpriteSetBuilder<TextureIdentifier>, Material>> consumers = spriteBuildingFunctions.get(mat);
            int i = 0;
            for (TextureIdentifier identifier : textureIds) {
                if (textures.containsKey(identifier)) {
                    i++;
                    continue;
                }
                Texture tex = loader.loadTexture(identifier);
                if (tex == null) {
                    for (Map.Entry<Predicate<Object>, TextureIdentifier> entry : fallbacks.entrySet()) {
                        if (entry.getKey().test(identifier)) {
                            tex = textures.get(entry.getValue());
                            break;
                        }
                    }
                    if (tex == null) continue;
                }
                textures.put(identifier, tex);
                mat.getTextures()[i] = tex;
                i++;
            }
            for (TriConsumer<MaterialSetBuilder<TextureIdentifier>, SpriteSetBuilder<TextureIdentifier>, Material> consumer : consumers) {
                consumer.accept(this, spriteSetBuilder, mat);
            }
            if (spriteSetBuilder.getSpriteSets().isEmpty()) {
                spriteSetBuilder.endSpriteSet();
            }
            for (SpriteSet set : spriteSetBuilder.getSpriteSets()) {
                mat.addSprite(set);
            }
            spriteSetBuilder.clearCache();
            mat.hookTextures();
        }
        MaterialSet materialSet = new MaterialSet(textures.values(), materials);
        clear();
        return materialSet;
    }

    /**
     * Discards collected textures, materials, and pending callbacks while retaining fallback rules.
     */
    public void clear() {
        textures.clear();
        materials.clear();
        currentTextureIds.clear();
        currentMaterialData = null;
        spriteSetBuilder.getSpriteSets().clear();
        spriteBuildingFunctions.clear();
        materialTextureIds.clear();
        currentSpriteBuildingFunctions.clear();
        materialByIds.clear();
    }
}

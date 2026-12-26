package cn.kycraft.lattice.rendering.models.uml.structure.material;

import com.google.common.collect.ImmutableMap;
import cn.kycraft.lattice.rendering.models.uml.structure.material.animators.Animatable;
import cn.kycraft.lattice.rendering.models.uml.structure.material.animators.Animator;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteSetData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector4f;

import java.util.*;

/**
 * Holds a material’s texture slots, name lookup and ordered sprite sets. Populate the name index with {@link #hookTextures()} after filling its slots.
 */
public class Material {

    /**
     * Live texture slots. The array length includes unfilled slots.
     */
    @Getter
    @NonNull
    private final Texture[] textures;

    /**
     * Live name index, populated explicitly from the slots.
     */
    @Getter
    private final Map<String, Texture> textureMap;

    /**
     * Material-specific data supplied by the loader.
     */
    @Getter
    private final MaterialData data;

    private final List<SpriteSet> sprites;

    /**
     * Retains the texture array and material data; creates an empty name index and sprite list.
     *
     * @param textures backing texture slots
     * @param data optional format-specific material data
     */
    public Material(@NotNull Texture[] textures, @Nullable MaterialData data) {
        this.textures = textures;
        this.textureMap = new HashMap<>();
        this.data = data;
        this.sprites = new ArrayList<>();
    }

    /**
     * Adds the currently non-null slots to the name index using each texture’s own ID. Later slots with the same ID win. Previous mappings under other IDs remain available.
     */
    public void hookTextures() {
        for (Texture texture : textures) {
            if (texture == null) continue;
            textureMap.put(texture.getId(), texture);
        }
    }

    /**
     * Appends a sprite set to the material’s ordered list.
     *
     * @param sprite set to append
     * @throws NullPointerException if the set is null
     */
    public void addSprite(@NonNull SpriteSet sprite) {
        sprites.add(sprite);
    }

    /**
     * Returns the capacity of the backing texture array, including unfilled slots.
     *
     * @return number of texture slots
     */
    public int getTextureCount() {
        return textures.length;
    }

    /**
     * Checks the name index populated by {@link #hookTextures()}.
     *
     * @param id texture identifier
     * @return whether the name index contains the key
     */
    public boolean hasTexture(String id) {
        return textureMap.containsKey(id);
    }

    /**
     * Looks up a texture in the name index.
     *
     * @param id texture identifier
     * @return the indexed texture, or {@code null} when absent
     */
    public Texture getTexture(String id) {
        return textureMap.get(id);
    }

    /**
     * Looks up a texture by name and supplies the given fallback for an absent key.
     *
     * @param id texture identifier
     * @param defaultTexture value returned for an absent key
     * @return the mapped texture or the supplied fallback
     */
    public Texture getTextureOrDefault(String id, Texture defaultTexture) {
        return textureMap.getOrDefault(id, defaultTexture);
    }

    /**
     * Returns the live list in insertion order. A {@link MaterialSet} builds its own slot indexes from this list at construction.
     *
     * @return the mutable sprite-set list
     */
    public List<SpriteSet> getSprites() {
        return sprites;
    }
}

package cn.kycraft.lattice.rendering.models.uml.structure.material;

import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteSetData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;

/**
 * An ordered, non-empty set of sprite entries, with slot zero serving as the fallback for an out-of-range index.
 */
public class SpriteSet implements AutoCloseable {

    private final Sprite[] sprites;

    /**
     * Optional format-specific metadata shared with the caller.
     */
    @Nullable
    @Getter
    private final SpriteSetData data;

    /**
     * Retains the supplied array and metadata. Later writes to an array slot are visible through this set.
     *
     * @param data optional format-specific metadata
     * @param sprites sprite slots in lookup order
     * @throws IllegalArgumentException if the array is empty
     */
    @SafeVarargs
    public SpriteSet(SpriteSetData data, Sprite... sprites) {
        this.sprites = sprites;
        if (sprites.length == 0) {
            throw new IllegalArgumentException("SpriteSet must have at least one sprite");
        }
        this.data = data;
    }

    /**
     * Returns the live array used by indexed lookup.
     *
     * @return the backing sprite slots
     */
    public Sprite[] getSprites() {
        return sprites;
    }

    /**
     * Returns the number of addressable slots.
     *
     * @return the backing array length
     */
    public int spriteSize() {
        return sprites.length;
    }

    /**
     * Selects a sprite by index, using slot zero for negative or out-of-range indices.
     *
     * @param index requested slot
     * @return the selected sprite, or the entry at index zero when the index is out of range
     */
    public Sprite getSprite(int index) {
        if (index < 0 || index >= sprites.length) {
            return sprites[0];
        }
        return sprites[index];
    }

    /**
     * Leaves the slots and their shared textures available for reuse.
     *
     * @throws Exception as declared by the close contract; this implementation returns normally
     */
    @Override
    public void close() throws Exception {}
}

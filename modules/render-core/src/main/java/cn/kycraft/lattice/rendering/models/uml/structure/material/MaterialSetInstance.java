package cn.kycraft.lattice.rendering.models.uml.structure.material;

import cn.kycraft.lattice.rendering.models.uml.structure.material.animators.Animator;
import cn.kycraft.lattice.rendering.models.uml.structure.material.animators.MaterialAnimation;
import lombok.Getter;
import cn.kycraft.lattice.rendering.models.uml.backend.ElementChanges;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Tracks selected sprite sets and sprite frames for one material-set instance. Local dirty bits support a current-frame consumer; the versioned {@link ElementChanges} supports independent readers across frames.
 */
public class MaterialSetInstance {

    /**
     * Shared indexed material definition.
     */
    @Getter
    private final MaterialSet materials;

    /**
     * Live mask of dirty material slots since the last local clear.
     */
    @Getter
    private final BitSet dirtyMaterials;

    /**
     * Selected sprite slot per indexed sprite set; the generated getter exposes the live lookup.
     */
    @Getter
    private final Map<SpriteSet, Integer> currentSprite;

    /**
     * Selected sprite-set slot per indexed material.
     */
    @Getter
    private final Map<Material, Integer> currentMatFrame;

    /**
     * Live mask indexed by flattened sprite-set slot.
     */
    @Getter
    private final BitSet dirtySprites;
    /**
     * Versioned changes indexed by material slot, retained across local dirty-mask clears.
     */
    @Getter
    private final ElementChanges changes;


    /**
     * Creates instance-local selections at frame zero for every material and sprite set in the definition. The initial dirty masks are empty.
     *
     * @param set indexed material definition shared by the instance
     */
    public MaterialSetInstance(MaterialSet set) {
        this.materials = set;
        currentSprite = new HashMap<>();
        currentMatFrame = new HashMap<>();
        dirtyMaterials = new BitSet(materials.getMaterials().length);
        dirtySprites = new BitSet(materials.getSpriteSets().length);
        changes = new ElementChanges(materials.getMaterials().length);
        for (SpriteSet spriteSet : set.getSpriteSets()) {
            currentSprite.put(spriteSet, 0);
        }
        for (Material material : materials.getMaterials()) {
            currentMatFrame.put(material, 0);
        }
    }

    /**
     * Checks membership in the material definition’s reverse index.
     *
     * @param material material to find
     * @return whether it is indexed in this set
     */
    public boolean containsMaterial(Material material) {
        return materials.getIndexByMaterial().containsKey(material);
    }

    /**
     * Reads the sprite slot selected inside the material’s current sprite set.
     *
     * @param material material to inspect
     * @return current sprite slot, or {@code -1} for an unindexed material or untracked sprite set
     * @throws IndexOutOfBoundsException if the indexed material has no selectable set at its current frame
     */
    public int getCurrentSpriteFrame(Material material) {
        if (!containsMaterial(material)) return -1;
        SpriteSet set = material.getSprites().get(getCurrentMatFrame(material));
        return currentSprite.getOrDefault(set, -1);
    }

    /**
     * Reads the selected index into the material’s list of sprite sets.
     *
     * @param material material to inspect
     * @return stored set index, or {@code -1} for a material without an entry
     */
    public int getCurrentMatFrame(Material material) {
        return currentMatFrame.getOrDefault(material, -1);
    }

    /**
     * Selects a set from the supplied material, clamping the stored frame to its current list. A material without a stored frame selects its first set.
     *
     * @param material material with at least one sprite set
     * @return the selected sprite set
     * @throws IllegalArgumentException if the material’s set list is empty
     */
    public SpriteSet getSpriteSet(Material material) {
        int frame = getCurrentMatFrame(material);
        frame = Math.clamp(frame, 0, material.getSprites().size() - 1);
        return material.getSprites().get(frame);
    }

    /**
     * Selects a material’s sprite-set frame, clamping to the available range. An actual frame change marks the material dirty. Unindexed materials and empty set lists retain their state.
     *
     * @param material material to update
     * @param frame requested sprite-set index
     */
    public void setCurrentMatFrame(Material material, int frame) {
        int matIndex = materials.getIndexByMaterial().getOrDefault(material, -1);
        if (matIndex == -1) return;
        if (material.getSprites().isEmpty()) return;
        frame = Math.clamp(frame, 0, material.getSprites().size() - 1);
        if (frame != currentMatFrame.getOrDefault(material, -1))
            markMaterialDirty(material);
        currentMatFrame.put(material, frame);
    }

    /**
     * Selects a sprite within the material’s active set, clamping to its valid slots. A change marks both the set and its indexed owner dirty; unindexed materials retain their state.
     *
     * @param material material to update
     * @param frame requested sprite slot
     * @throws IndexOutOfBoundsException if the indexed material has no selectable set at its current frame
     */
    public void setCurrentSpriteFrame(Material material, int frame) {
        if (!containsMaterial(material)) return;
        int currentMatFrame = getCurrentMatFrame(material);
        SpriteSet spriteSet = material.getSprites().get(currentMatFrame);
        int idx = Math.clamp(frame, 0, spriteSet.spriteSize() - 1);
        if (idx != currentSprite.getOrDefault(spriteSet, -1))
            markSpriteSetDirty(spriteSet);
        currentSprite.put(spriteSet, idx);
    }

    /**
     * Resolves the selected sprite through the material’s active sprite set.
     *
     * @param material material to inspect
     * @return the selected sprite, or {@code null} for an unindexed material
     * @throws IndexOutOfBoundsException if the indexed material has no selectable set at its current frame
     */
    @Nullable
    public Sprite getSprite(Material material) {
        if (!containsMaterial(material)) return null;
        int currentMatFrame = getCurrentMatFrame(material);
        SpriteSet spriteSet = material.getSprites().get(currentMatFrame);
        return spriteSet.getSprite(currentSprite.getOrDefault(spriteSet, 0));
    }

    /**
     * Sets the material’s local dirty bit and publishes a new change version, including repeated marks of the same slot. An unindexed material leaves both unchanged.
     *
     * @param material material to mark
     */
    public void markMaterialDirty(Material material) {
        int index = materials.getIndexByMaterial().getOrDefault(material, -1);
        if (index == -1) return;
        dirtyMaterials.set(index);
        changes.mark(index);
    }

    /**
     * Sets the flattened sprite-set bit and marks the set’s indexed owner material dirty.
     *
     * @param spriteSet sprite set indexed by the shared material definition
     * @throws NullPointerException if the set has no indexed owner
     */
    public void markSpriteSetDirty(SpriteSet spriteSet) {
        Material mat = materials.getMaterial(spriteSet);
        markMaterialDirty(mat);
        dirtySprites.set(materials.getIndexBySpriteSet().get(spriteSet));
    }

    /**
     * Clears both local dirty masks while preserving selected frames and the version history for outstanding readers.
     */
    public void clearDirty() {
        dirtySprites.clear();
        dirtyMaterials.clear();
    }

    /**
     * Checks both local masks.
     *
     * @return whether any material or flattened sprite set has a dirty bit
     */
    public boolean isDirty() {
        return !dirtySprites.isEmpty() || !dirtyMaterials.isEmpty();
    }
}

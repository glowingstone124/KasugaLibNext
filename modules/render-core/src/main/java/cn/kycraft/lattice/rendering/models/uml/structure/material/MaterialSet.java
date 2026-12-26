package cn.kycraft.lattice.rendering.models.uml.structure.material;

import cn.kycraft.lattice.rendering.models.uml.structure.material.animators.Animator;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.SpriteSetData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import lombok.Getter;
import lombok.NonNull;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/**
 * Flattens a material collection and its sprite sets into indexed arrays. Input collection order and each material’s current sprite order determine the initial layout.
 */
public class MaterialSet {

    /**
     * Snapshot of input texture references in collection order. The array itself is exposed by the generated getter.
     */
    @Getter
    @NonNull
    private final Texture[] textures;

    /**
     * Snapshot of input material references in collection order.
     */
    @Getter
    @NonNull
    private final Material[] materials;

    /**
     * All sprite-set slots in material order, including repeated sets.
     */
    @Getter
    private final SpriteSet[] spriteSets;

    /**
     * Material index for each flattened sprite-set slot.
     */
    @Getter
    private final Integer[] materialBySprites;

    /**
     * Lookup from a material to its last occurrence in the input order.
     */
    @Getter
    private final Map<Material, Integer> indexByMaterial;

    /**
     * Lookup from a sprite set to its last occurrence in the flattened slots.
     */
    @Getter
    private final Map<SpriteSet, Integer> indexBySpriteSet;

    /**
     * Indexes a single texture and a single material, including all sprite sets currently attached to that material.
     *
     * @param texture texture to include
     * @param material material to index
     */
    public MaterialSet(@NotNull Texture texture, @NotNull Material material) {
        this(java.util.List.of(texture), java.util.List.of(material));
    }

    /**
     * Copies the texture and material references into arrays and indexes the material-to-sprite associations visible at construction.
     * Repeated sprite sets occupy separate slots; reverse lookup selects their last slot.
     *
     * @param textures texture references in desired order
     * @param materials materials whose sprite sets should be indexed
     */
    public MaterialSet(Collection<Texture> textures, @NonNull Collection<Material> materials) {
        this.textures = textures.toArray(new Texture[0]);
        this.materials = materials.toArray(new Material[0]);
        ArrayList<SpriteSet> spriteSets = new ArrayList<>();
        ArrayList<Integer> materialBySprites = new ArrayList<>();
        indexByMaterial = new HashMap<>();
        indexBySpriteSet = new HashMap<>();
        int i = 0, j = 0;
        for (Material material : materials) {
            indexByMaterial.put(material, i);
            for (SpriteSet spriteSet : material.getSprites()) {
                spriteSets.add(spriteSet);
                indexBySpriteSet.put(spriteSet, j++);
                materialBySprites.add(i);
            }
            i++;
        }
        this.spriteSets = spriteSets.toArray(new SpriteSet[0]);
        this.materialBySprites = materialBySprites.toArray(new Integer[0]);
    }

    /**
     * Resolves the owner of an indexed sprite set; if it occurs more than once, selects the owner at the last occurrence.
     *
     * @param set sprite set indexed at construction
     * @return the material at the recorded owner index
     * @throws NullPointerException if the set has no entry in the reverse lookup
     */
    public Material getMaterial(SpriteSet set) {
        return materials[materialBySprites[indexBySpriteSet.get(set)]];
    }
}

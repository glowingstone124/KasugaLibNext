package cn.kycraft.lattice.rendering.models.uml.structure.material.data;

/**
 * Supplies renderer-facing material settings: alpha classification, the mask threshold,
 * and how baked atlas coordinates map into a sprite.
 */
public interface MaterialData {

    /**
     * Classifies how the renderer handles material coverage. The default is {@link MaterialAlphaMode#OPAQUE}.
     *
     * @return the material’s renderer-facing alpha mode
     */
    default MaterialAlphaMode alphaMode() {
        return MaterialAlphaMode.OPAQUE;
    }

    /**
     * Supplies the threshold used when {@link #alphaMode()} is {@link MaterialAlphaMode#MASK}.
     *
     * @return the mask threshold; the default is {@code 0.5f}
     */
    default float alphaCutoff() {
        return 0.5f;
    }

    /**
     * Whether baked atlas coordinates clamp to the sprite's closed UV bounds.
     * The default repeats coordinates outside the unit interval.
     *
     * @return true for materials that use the sprite as a fixed UV canvas
     */
    default boolean clampAtlasUv() {
        return false;
    }
}

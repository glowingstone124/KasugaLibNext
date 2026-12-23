package cn.kycraft.lattice.rendering.models.uml.structure.material.data;

public interface MaterialData {

    /**
     * The renderer-facing alpha mode. Legacy/custom material data defaults to
     * opaque so an absent contract cannot accidentally enter the translucent
     * path.
     */
    default MaterialAlphaMode alphaMode() {
        return MaterialAlphaMode.OPAQUE;
    }

    /** The MASK threshold. Ignored for OPAQUE and BLEND materials. */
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

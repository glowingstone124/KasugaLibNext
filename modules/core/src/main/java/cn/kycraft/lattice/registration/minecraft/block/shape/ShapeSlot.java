package cn.kycraft.lattice.registration.minecraft.block.shape;

/**
 * The six independent Minecraft queries a compiled block-state shape plan can answer. Each slot accepts geometry, delegation or an alias.
 */
public enum ShapeSlot {
    /**
     * Outline and selection geometry returned by the block-state shape query.
     */
    SHAPE,
    /**
     * Geometry used by collision queries; selected states may clip it to the anchor cell.
     */
    COLLISION,
    /**
     * Geometry returned by the visual-shape query.
     */
    VISUAL,
    /**
     * Geometry returned by the interaction-shape query.
     */
    INTERACTION,
    /**
     * Face-support geometry; an unspecified slot can derive from the bound collision geometry.
     */
    SUPPORT,
    /**
     * Occlusion geometry; an unspecified slot can derive from the bound outline geometry for a state that can occlude.
     */
    OCCLUSION
}

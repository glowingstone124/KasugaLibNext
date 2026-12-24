package cn.kycraft.lattice.rendering.models.uml.backend;

/** Lighting intent for one model instance; the host backend supplies the actual light sources. */
public enum ModelLightingMode {
    /**
     * Selects the model's physically based material lighting.
     */
    PBR,
    /**
     * Selects Minecraft-style lighting: directional block shading in the world and
     * diffuse item lighting when rendered as an item.
     */
    BLOCK
}

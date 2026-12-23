package cn.kycraft.lattice.rendering.output.mc;

import net.minecraft.world.entity.Entity;

/**
 * Camera-local targeting tolerance. Never changes the entity's collision box.
 * Direct hits take priority over assisted hits. Candidate lookup uses current boxes with
 * two blocks of interpolation slack; teleports or faster movement may miss for a frame.
 */
@FunctionalInterface
public interface CameraEntityPickRule {
    /** Hard bound for the spatial query, in blocks per face. */
    double MAX_INFLATION = 4;
    /** Rule that accepts only direct hits. */
    CameraEntityPickRule EXACT = (entity, distance) -> 0;

    /**
     * Additional blocks per face for a near miss. Runs on demand on the render thread for
     * pickable candidates allowed by the camera's entity filter. Distance is measured from
     * the ray start to the entity's interpolated position. Negative or non-finite values
     * disable assistance; values above {@link #MAX_INFLATION} are clamped.
     *
     * @param entity candidate entity
     * @param distance distance from the ray start to the interpolated entity position
     * @return extra collision-box inflation in blocks per face
     */
    double inflation(Entity entity, double distance);

    /**
     * Creates a constant margin in the range from zero to four blocks.
     *
     * @param blocks margin in blocks per face
     * @return constant pick rule
     */
    static CameraEntityPickRule fixed(double blocks) {
        if (!(blocks >= 0 && blocks <= MAX_INFLATION))
            throw new IllegalArgumentException("Entity pick inflation must be in [0, " + MAX_INFLATION + "]");
        return blocks == 0 ? EXACT : (entity, distance) -> blocks;
    }
}

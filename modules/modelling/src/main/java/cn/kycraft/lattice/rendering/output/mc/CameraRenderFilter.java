package cn.kycraft.lattice.rendering.output.mc;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import java.util.Objects;

/**
 * Visibility rules for a detached camera. A rule returns true for content that may be drawn.
 *
 * @param blocks block visibility rule
 * @param entities entity visibility rule
 * @param particles particle-position visibility rule
 * @param hideTrees whether tree foliage and connected logs are hidden
 */
public record CameraRenderFilter(BlockRule blocks, EntityRule entities, PositionRule particles, boolean hideTrees) {
    /** Filter that allows all camera content. */
    public static final CameraRenderFilter ALL = new CameraRenderFilter(BlockRule.ALL, EntityRule.ALL, PositionRule.ALL);

    /** Hide non-persistent tree foliage and its connected logs in the camera's chunk snapshots. */
    public static final CameraRenderFilter GOD_VIEW = new CameraRenderFilter(
            BlockRule.ALL, EntityRule.ALL, PositionRule.ALL, true);

    /**
     * Creates a filter with tree hiding disabled.
     *
     * @param blocks block visibility rule
     * @param entities entity visibility rule
     * @param particles particle-position visibility rule
     */
    public CameraRenderFilter(BlockRule blocks, EntityRule entities, PositionRule particles) {
        this(blocks, entities, particles, false);
    }

    /**
     * Validates a camera visibility filter.
     *
     * @param blocks block visibility rule
     * @param entities entity visibility rule
     * @param particles particle-position visibility rule
     * @param hideTrees whether tree foliage and connected logs are hidden
     */
    public CameraRenderFilter {
        Objects.requireNonNull(blocks, "blocks");
        Objects.requireNonNull(entities, "entities");
        Objects.requireNonNull(particles, "particles");
    }

    /**
     * Replaces the block visibility rule.
     *
     * @param rule replacement block rule
     * @return copied filter
     */
    public CameraRenderFilter withBlocks(BlockRule rule) { return new CameraRenderFilter(rule, entities, particles, hideTrees); }
    /**
     * Replaces the entity visibility rule.
     *
     * @param rule replacement entity rule
     * @return copied filter
     */
    public CameraRenderFilter withEntities(EntityRule rule) { return new CameraRenderFilter(blocks, rule, particles, hideTrees); }
    /**
     * Replaces the particle-position visibility rule.
     *
     * @param rule replacement particle-position rule
     * @return copied filter
     */
    public CameraRenderFilter withParticles(PositionRule rule) { return new CameraRenderFilter(blocks, entities, rule, hideTrees); }

    /**
     * Sets or replaces the block bounds, with an inclusive minimum and exclusive maximum.
     *
     * @param bounds world-coordinate block bounds
     * @return copied filter with bounded block visibility
     */
    public CameraRenderFilter withBlockBounds(AABB bounds) {
        return withBlocks(new BoundedBlocks(bounds, unboundedRule(blocks)));
    }

    static BlockRule unboundedRule(BlockRule rule) {
        return rule instanceof BoundedBlocks bounded ? bounded.rule() : rule;
    }

    static AABB blockBounds(BlockRule rule) {
        return rule instanceof BoundedBlocks bounded ? bounded.bounds() : null;
    }

    private record BoundedBlocks(AABB bounds, BlockRule rule) implements BlockRule {
        BoundedBlocks {
            Objects.requireNonNull(bounds, "bounds");
            if (bounds.hasNaN()) throw new IllegalArgumentException("Camera block bounds contain NaN");
        }

        @Override
        public boolean test(int x, int y, int z, BlockState state) {
            return bounds.contains(x, y, z) && rule.test(x, y, z, state);
        }
    }

    /** Rule used to decide whether a block is visible. */
    @FunctionalInterface
    public interface BlockRule {
        /** Rule that allows every block. */
        BlockRule ALL = (x, y, z, state) -> true;

        /**
         * Tests a block when rebuilding camera chunks or resolving a pick. Chunk build workers
         * may also ask about neighboring blocks; picking calls this on the render thread.
         * Keep the rule immutable and thread-safe.
         *
         * @param x block X in world coordinates
         * @param y block Y in world coordinates
         * @param z block Z in world coordinates
         * @param state the block state at those coordinates
         * @return whether the rule allows the block
         */
        boolean test(int x, int y, int z, BlockState state);
    }

    /** Rule used to decide whether an entity is visible. */
    @FunctionalInterface
    public interface EntityRule {
        /** Rule that allows every entity. */
        EntityRule ALL = (x, y, z, entity) -> true;

        /**
         * Tests visibility on the render thread, including when selecting entity picks.
         *
         * @param x entity's interpolated world X
         * @param y entity's interpolated world Y
         * @param z entity's interpolated world Z
         * @param entity the client-side entity being evaluated
         * @return whether the rule allows the entity
         */
        boolean test(double x, double y, double z, Entity entity);
    }

    /** Rule used to decide whether a particle position is visible. */
    @FunctionalInterface
    public interface PositionRule {
        /** Rule that allows every particle position. */
        PositionRule ALL = (x, y, z) -> true;

        /**
         * Tests a particle position on the render thread.
         *
         * @param x particle world X
         * @param y particle world Y
         * @param z particle world Z
         * @return whether the rule allows the position
         */
        boolean test(double x, double y, double z);
    }
}

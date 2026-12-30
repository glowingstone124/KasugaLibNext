package cn.kycraft.lattice.create.interaction;

import com.simibubi.create.content.contraptions.ContraptionHandler;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.*;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Ray against named parts in a carriage's local space. The same query works on both sides.
 * <p>Picks named carriage-local hit boxes along the player's view ray on either logical side.
 */
public final class CarriagePartPicker {
    private CarriagePartPicker() {}

    /**
     * A selected part and its carriage-local intersection point.
     *
     * @param <T> caller-defined part identifier type
     * @param entity carriage entity whose visitor supplied the box
     * @param owner immutable owner position recorded by the picker
     * @param part caller-supplied part value
     * @param local intersection point in carriage coordinates
     */
    public record Hit<T>(CarriageContraptionEntity entity, BlockPos owner, T part, Vec3 local) {
        /**
         * Converts the carriage-local hit to an offset from the owner block's lower corner; a protruding
         * part can give an offset outside the unit cube.
         *
         * @return block-relative hit coordinates
         */
        public Vec3 inBlock() {
            return local.subtract(Vec3.atLowerCornerOf(owner));
        }
    }

    /**
     * Supplies the selectable boxes of one carriage to the current ray.
     *
     * @param <T> caller-defined part identifier type
     */
    @FunctionalInterface
    public interface Parts<T> {
        /**
         * Offers boxes for this carriage with the supplied ray; unreported geometry is not selectable as a
         * part.
         *
         * @param entity entity whose local transform is in use
         * @param car its carriage contraption
         * @param ray visitor's receiver for named boxes
         */
        void visit(CarriageContraptionEntity entity, CarriageContraption car, Ray<T> ray);
    }

    /**
     * The segment from the player's eye into one carriage's local frame; submitted boxes compete by
     * squared distance.
     *
     * @param <T> caller-defined part identifier type
     */
    public static final class Ray<T> {
        private final Vec3 start, end;
        private final CarriageContraptionEntity entity;
        private double distance;
        private Hit<T> hit;

        private Ray(CarriageContraptionEntity entity, Vec3 start, Vec3 end, double distance) {
            this.entity = entity;
            this.start = start;
            this.end = end;
            this.distance = distance;
        }

        /**
         * Reads the eye position transformed into this carriage's coordinates at the requested
         * interpolation fraction.
         *
         * @return local origin of the picking ray
         */
        public Vec3 origin() {
            return start;
        }

        /**
         * Boxes may extend outside the owner cell. Call several times for a multipart shape.
         * <p>Tests a box in carriage coordinates. Several boxes may share an owner, and they may protrude
         * beyond its cell. A box containing the origin has distance zero. Hidden portal cells are ignored;
         * an equal-distance hit does not replace the first.
         *
         * @param owner owner cell in carriage coordinates
         * @param part value returned for this part
         * @param bounds local-space bounds; not implicitly offset by owner
         */
        public void box(BlockPos owner, T part, AABB bounds) {
            if (entity.getContraption().isHiddenInPortal(owner)) return;
            var point = bounds.contains(start) ? start : bounds.clip(start, end).orElse(null);
            if (point == null) return;
            double d = start.distanceToSqr(point);
            if (d >= distance) return;
            distance = d;
            hit = new Hit<>(entity, owner.immutable(), part, point);
        }
    }

    /**
     * One candidate for a ray query, valid for the current world sample.
     * @param entity live carriage providing the transform
     * @param carriage structure attached to the entity
     * @param start ray origin in carriage-local blocks
     * @param end ray endpoint in carriage-local blocks
     */
    public record Candidate(CarriageContraptionEntity entity, CarriageContraption carriage,
                            Vec3 start, Vec3 end) {}

    /**
     * Finds carriages along a world-space segment on the level's game thread. Callers clip the
     * segment to their reach and world obstacles, then test the returned local rays against parts.
     *
     * @param level world being queried on either logical side
     * @param start world-space origin in blocks
     * @param end world-space endpoint in blocks
     * @param partial interpolation fraction for carriage rotation
     * @param padding non-negative allowance in blocks for parts projecting outside the structure
     * @return a fresh list of candidates for this sample
     */
    public static List<Candidate> candidates(Level level, Vec3 start, Vec3 end, float partial, double padding) {
        var result = new ArrayList<Candidate>();
        // A distant pivot can be outside the queried entity sections. Create's translated
        // entity box also misses pitched ends, so use the same transform as the precise hit.
        for (var ref : ContraptionHandler.loadedContraptions.get(level).values()) {
            if (!(ref.get() instanceof CarriageContraptionEntity entity) || entity.isRemoved()
                    || entity.level() != level || !(entity.getContraption() instanceof CarriageContraption car))
                continue;
            Vec3 from = entity.toLocalVector(start, partial);
            Vec3 to = entity.toLocalVector(end, partial);
            if (car.bounds != null && !car.bounds.intersects(new AABB(from, to).inflate(padding))) continue;
            result.add(new Candidate(entity, car, from, to));
        }
        return result;
    }

    /**
     * Picks the nearest reported part within the player's interaction reach. The world outline clips
     * the ray first; solid-render cells on any nearby carriage can then occlude the winner, except its
     * own owner cell. An occluded winner yields no hit rather than a fallback to another candidate.
     *
     * @param <T> caller-defined part identifier type
     * @param player player whose eye, look direction and block interaction range define the ray
     * @param partial interpolation fraction for the eye and carriage transforms
     * @param parts visitor that reports local selectable boxes
     * @return nearest visible hit, or null for no hit, a spectator or a dead player
     */
    public static <T> @Nullable Hit<T> pick(Player player, float partial, Parts<T> parts) {
        if (!player.isAlive() || player.isSpectator()) return null;
        var level = player.level();
        var eye = player.getEyePosition(partial);
        var end = eye.add(player.getViewVector(partial).scale(player.blockInteractionRange()));
        var wall =
                level.clip(
                        new ClipContext(
                                eye,
                                end,
                                ClipContext.Block.OUTLINE,
                                ClipContext.Fluid.NONE,
                                player));
        if (wall.getType() == HitResult.Type.BLOCK) end = wall.getLocation();
        var nearby = candidates(level, eye, end, partial, 2);
        Hit<T> found = null;
        double nearest = Double.MAX_VALUE;
        for (var candidate : nearby) {
            var ray = new Ray<T>(candidate.entity(), candidate.start(), candidate.end(), nearest);
            parts.visit(candidate.entity(), candidate.carriage(), ray);
            if (ray.hit != null) {
                nearest = ray.distance;
                found = ray.hit;
            }
        }
        if (found == null) return null;
        // A part can project through its own anchor cell. Never pick it through a solid
        // wall of this or another car. Traverse just the cells in front of the winning hit.
        Vec3 point = found.entity().toGlobalVector(found.local(), partial);
        for (var other : nearby) {
            var entity = other.entity();
            var car = other.carriage();
            var blocks = new ContraptionBlockView(car, level);
            boolean blocked =
                    BlockGetter.traverseBlocks(
                            other.start(),
                            entity.toLocalVector(point, partial),
                            found,
                            (candidate, pos) -> {
                                if (candidate.entity() == entity && pos.equals(candidate.owner())
                                        || car.isHiddenInPortal(pos)) return null;
                                var state = blocks.getBlockState(pos);
                                return state.isSolidRender(blocks, pos) ? Boolean.TRUE : null;
                            },
                            candidate -> false);
            if (blocked) return null;
        }
        return found;
    }
}

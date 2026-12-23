package cn.kycraft.lattice.create.interaction;

import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;

import org.jetbrains.annotations.Nullable;

/** Ray against named parts in a carriage's local space. The same query works on both sides. */
public final class CarriagePartPicker {
    private CarriagePartPicker() {}

    public record Hit<T>(CarriageContraptionEntity entity, BlockPos owner, T part, Vec3 local) {
        /** Coordinate within the owning block, also useful for displays and buttons. */
        public Vec3 inBlock() {
            return local.subtract(Vec3.atLowerCornerOf(owner));
        }
    }

    @FunctionalInterface
    public interface Parts<T> {
        void visit(CarriageContraptionEntity entity, CarriageContraption car, Ray<T> ray);
    }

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

        public Vec3 origin() {
            return start;
        }

        /** Boxes may extend outside the owner cell. Call several times for a multipart shape. */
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

    public static <T> @Nullable Hit<T> pick(Player player, float partial, Parts<T> parts) {
        if (!player.isAlive() || player.isSpectator()) return null;
        var level = player.level();
        var eye = player.getEyePosition(partial);
        var end = eye.add(player.getViewVector(partial).scale(player.blockInteractionRange()));
        var nearby =
                level.getEntitiesOfClass(
                        CarriageContraptionEntity.class, new AABB(eye, end).inflate(2));
        if (nearby.isEmpty()) return null;
        var wall =
                level.clip(
                        new ClipContext(
                                eye,
                                end,
                                ClipContext.Block.OUTLINE,
                                ClipContext.Fluid.NONE,
                                player));
        if (wall.getType() == HitResult.Type.BLOCK) end = wall.getLocation();
        Hit<T> found = null;
        double nearest = Double.MAX_VALUE;
        for (var entity : nearby) {
            if (!(entity.getContraption() instanceof CarriageContraption car)) continue;
            var ray =
                    new Ray<T>(
                            entity,
                            entity.toLocalVector(eye, partial),
                            entity.toLocalVector(end, partial),
                            nearest);
            parts.visit(entity, car, ray);
            if (ray.hit != null) {
                nearest = ray.distance;
                found = ray.hit;
            }
        }
        if (found == null) return null;
        // A part can project through its own anchor cell. Never pick it through a solid
        // wall of this or another car. Traverse just the cells in front of the winning hit.
        Vec3 point = found.entity().toGlobalVector(found.local(), partial);
        for (var entity : nearby) {
            if (!(entity.getContraption() instanceof CarriageContraption car)) continue;
            var blocks = new ContraptionBlockView(car, level);
            boolean blocked =
                    BlockGetter.traverseBlocks(
                            entity.toLocalVector(eye, partial),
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

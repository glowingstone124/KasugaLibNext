package cn.kycraft.lattice.create.interaction;

import com.simibubi.create.content.contraptions.Contraption;
import cn.kycraft.lattice.registration.minecraft.block.shape.BlockShapeBindings;
import cn.kycraft.lattice.registration.minecraft.block.shape.ShapeSlot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

/**
 * Resolves a captured block's selection geometry and combines Create's ordinary hit with any nearer opted-in shape. All ray endpoints and hit locations passed here are in contraption-local space.
 */
public final class ContraptionInteractionShapes {
    private ContraptionInteractionShapes() {
    }

    /**
     * Gives a block implementing {@link ContraptionShapeProvider} first choice of geometry. A block with installed shape bindings uses its selection slot with a local-view native fallback. An ordinary block simply returns {@code original.get()}.
     *
     * @param state block state to query
     * @param contraption source of captured states and block entities
     * @param dimensions supplies height limits for the local view
     * @param localPos anchor of the queried block in contraption-local coordinates
     * @param original ordinary Create selection query for a block without an opt-in
     * @return block-relative selection geometry
     */
    public static VoxelShape shape(
            BlockState state,
            Contraption contraption,
            BlockGetter dimensions,
            BlockPos localPos,
            Supplier<VoxelShape> original
    ) {
        if (state.getBlock() instanceof ContraptionShapeProvider provider) {
            return provider.getContraptionShape(
                    state,
                    new ContraptionBlockView(contraption, dimensions),
                    localPos
            );
        }
        if (!BlockShapeBindings.isInstalled(state.getBlock())) {
            return original.get();
        }
        return localShape(
                state,
                new ContraptionBlockView(contraption, dimensions),
                localPos
        );
    }

    /**
     * Clips the local ray against the visible captured blocks that provide or bind selection geometry, including shapes extending beyond their anchors. A strictly nearer hit replaces the current result; a native hit wins an exact distance tie.
     *
     * @param contraption source of captured blocks and portal visibility
     * @param dimensions supplies world height bounds to the captured-block view
     * @param localOrigin local ray start, used to compare hit distances
     * @param localTarget local ray end
     * @param nativeHit Create's existing local hit, or {@code null} for a native miss
     * @return nearest retained block hit, or {@code null} when neither path hits
     */
    public static @Nullable BlockHitResult pick(
            Contraption contraption,
            BlockGetter dimensions,
            Vec3 localOrigin,
            Vec3 localTarget,
            @Nullable BlockHitResult nativeHit
    ) {
        BlockHitResult closest = nativeHit;
        double distance = nativeHit == null ? Double.POSITIVE_INFINITY
                : localOrigin.distanceToSqr(nativeHit.getLocation());
        BlockGetter localBlocks = new ContraptionBlockView(contraption, dimensions);
        for (var entry : contraption.getBlocks().entrySet()) {
            BlockPos localPos = entry.getKey();
            BlockState state = entry.getValue().state();
            ContraptionShapeProvider provider = state.getBlock() instanceof ContraptionShapeProvider candidate
                    ? candidate : null;
            if ((provider == null && !BlockShapeBindings.isInstalled(state.getBlock()))
                    || contraption.isHiddenInPortal(localPos)) {
                continue;
            }
            VoxelShape shape = provider == null
                    ? localShape(state, localBlocks, localPos)
                    : provider.getContraptionShape(state, localBlocks, localPos);
            BlockHitResult hit = shape.clip(localOrigin, localTarget, localPos);
            if (hit == null) {
                continue;
            }
            double candidateDistance = localOrigin.distanceToSqr(hit.getLocation());
            if (candidateDistance < distance) {
                closest = hit;
                distance = candidateDistance;
            }
        }
        return closest;
    }

    private static VoxelShape localShape(
            BlockState state,
            BlockGetter localBlocks,
            BlockPos localPos
    ) {
        return BlockShapeBindings.resolve(
                state,
                ShapeSlot.SHAPE,
                () -> state.getShape(localBlocks, localPos)
        );
    }
}

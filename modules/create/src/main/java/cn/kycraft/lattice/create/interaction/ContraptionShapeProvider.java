package cn.kycraft.lattice.create.interaction;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Supplies a captured block's selection shape for Create contraptions. Implement this on a block whose shape depends on nearby captured states, its block entity, or geometry outside the block's own cell.
 */
public interface ContraptionShapeProvider {
    /**
     * Computes selection geometry relative to the anchor block. The picker applies {@code localPos} when clipping; shapes may extend beyond the unit cell. Read neighbors through {@code localBlocks} in contraption-local coordinates.
     *
     * @param state state of the captured block at the anchor
     * @param localBlocks live captured-block view; height bounds come from the supplied dimension
     * @param localPos anchor position within the contraption
     * @return block-relative selection geometry, or an empty shape for no selection
     */
    VoxelShape getContraptionShape(BlockState state, BlockGetter localBlocks, BlockPos localPos);
}

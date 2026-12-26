package cn.kycraft.lattice.create.interaction;

import com.simibubi.create.content.contraptions.Contraption;
import cn.kycraft.lattice.create.CreateContraptionBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Live block view in the moving structure's local coordinate space. States, fluids and block entities come from captured cells; the supplied dimension contributes only vertical bounds.
 */
public final class ContraptionBlockView implements BlockGetter {
    private final Contraption contraption;
    private final BlockGetter dimensions;

    /**
     * Retains the two views so later changes to captured cells remain visible.
     *
     * @param contraption source of captured blocks
     * @param dimensions source of height and minimum build height
     * @throws NullPointerException if either argument is null
     */
    public ContraptionBlockView(Contraption contraption, BlockGetter dimensions) {
        this.contraption = Objects.requireNonNull(contraption, "contraption");
        this.dimensions = Objects.requireNonNull(dimensions, "dimensions");
    }

    /**
     * Reads the currently captured state at a local cell.
     *
     * @param pos contraption-local block position
     * @return captured state, or the default air state for an uncaptured cell
     */
    @Override
    public BlockState getBlockState(BlockPos pos) {
        var info = contraption.getBlocks().get(pos);
        return info == null ? Blocks.AIR.defaultBlockState() : info.state();
    }

    /**
     * Resolves a captured cell through the client-side Create block-entity view. Removing its block makes the cell empty even if a stale entity is still present in Create's client storage.
     *
     * @param pos contraption-local block position
     * @return captured block entity, or {@code null} for an empty cell or absent entity
     */
    @Override
    public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
        return contraption.getBlocks().containsKey(pos)
                ? CreateContraptionBlockEntities.get(contraption, pos) : null;
    }

    /**
     * Obtains the fluid state of the captured block at this cell, including the empty fluid of an uncaptured air cell.
     *
     * @param pos contraption-local block position
     * @return fluid state of the local block state
     */
    @Override
    public FluidState getFluidState(BlockPos pos) {
        return getBlockState(pos).getFluidState();
    }

    /**
     * Reads the vertical span from the dimension supplied at construction.
     *
     * @return dimension height in blocks
     */
    @Override
    public int getHeight() {
        return dimensions.getHeight();
    }

    /**
     * Reads the build floor from the dimension supplied at construction.
     *
     * @return minimum dimension build Y
     */
    @Override
    public int getMinBuildHeight() {
        return dimensions.getMinBuildHeight();
    }
}

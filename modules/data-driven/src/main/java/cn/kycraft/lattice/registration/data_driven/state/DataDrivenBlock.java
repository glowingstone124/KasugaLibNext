package cn.kycraft.lattice.registration.data_driven.state;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;

/** Plain block with a state definition supplied by the data-driven registration pipeline. */
public class DataDrivenBlock extends Block {
    /**
     * Creates a block whose state definition is populated from the current state-property context.
     *
     * @param properties block properties
     */
    public DataDrivenBlock(Properties properties) {
        super(properties);
        registerDefaultState(StatePropertyContext.applyDefaults(defaultBlockState()));
    }

    @Override
    /** Adds the state properties declared by the active data-driven definition. */
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        StatePropertyContext.addTo(builder);
    }

    @Override
    /** Notifies state-property listeners after a block state changes. */
    public void onBlockStateChange(LevelReader level, BlockPos pos, BlockState oldState, BlockState newState) {
        super.onBlockStateChange(level, pos, oldState, newState);
        StateProperty.notifyChanges(level, pos, oldState, newState);
    }
}

package cn.kycraft.lattice.registration.data_driven.state;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;

/** Plain block with a state definition supplied by the data-driven registration pipeline. */
public class DataDrivenBlock extends Block {
    /**
     * Constructs the block using the state properties supplied by the active registration context.
     * Without a scoped property set, the block retains its ordinary Minecraft defaults.
     *
     * @param properties Minecraft settings for the block
     */
    public DataDrivenBlock(Properties properties) {
        super(properties);
        registerDefaultState(StatePropertyContext.applyDefaults(defaultBlockState()));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        StatePropertyContext.addTo(builder);
    }

    /**
     * Runs the normal Minecraft hook and then forwards same-block property changes to Lattice listeners.
     *
     * @param level the level reporting the change
     * @param pos the changed position
     * @param oldState the state before the change
     * @param newState the state after the change
     */
    @Override
    public void onBlockStateChange(LevelReader level, BlockPos pos, BlockState oldState, BlockState newState) {
        super.onBlockStateChange(level, pos, oldState, newState);
        StateProperty.notifyChanges(level, pos, oldState, newState);
    }
}

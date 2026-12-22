package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelBlock;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyTickers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.jetbrains.annotations.Nullable;

/**
 * Placeable preview block whose model is rendered by a {@link LivePreviewBlockEntity}.
 *
 * <p>The block has a full targeting/collision cube and renders through the entity model
 * pipeline, so no baked block model is required. It has no associated item, no loot table and
 * cannot be broken outside creative mode; placement and removal are driven by
 * {@code /lattice_preview}.
 */
public class LivePreviewBlock extends Block implements EntityBlock {
    /** Horizontal facing property used for placement yaw. */
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    private static final VoxelShape SHAPE = Block.box(0, 0, 0, 16, 16, 16);

    /**
     * Creates the preview block with the supplied block properties.
     *
     * @param properties block properties configured by the registration
     */
    public LivePreviewBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FACING);
    }

    @Override
    public @Nullable BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    /**
     * Returns the complete cube targeting outline for the preview block.
     *
     * @param state block state
     * @param level level view
     * @param pos block position
     * @param context collision context
     * @return full block shape
     */
    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    /**
     * Returns the complete cube collision shape.
     *
     * @param state block state
     * @param level level view
     * @param pos block position
     * @param context collision context
     * @return full block collision shape
     */
    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    /**
     * Prevents survival players from making any breaking progress. Creative players keep the
     * normal destroy speed so they can remove the block, with no drops.
     *
     * @param state block state
     * @param player player breaking the block
     * @param level level view
     * @param pos block position
     * @return zero for non-creative players, otherwise the vanilla progress
     */
    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (!player.isCreative()) {
            return 0.0F;
        }
        return super.getDestroyProgress(state, player, level, pos);
    }

    /**
     * Suppresses all item drops when the block is destroyed, including creative destruction.
     *
     * @param level server level
     * @param player destroying player
     * @param pos block position
     * @param state destroyed block state
     * @param blockEntity destroyed block entity, if present
     * @param tool tool used by the player
     */
    @Override
    public void playerDestroy(
            Level level,
            Player player,
            BlockPos pos,
            BlockState state,
            @Nullable BlockEntity blockEntity,
            ItemStack tool
    ) {
        // Preview blocks never drop items or have a loot table.
    }

    @Override
    public @Nullable BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new LivePreviewBlockEntity(LivePreviewRegistrar.blockEntityType(), pos, state);
    }

    @Override
    public @Nullable <T extends BlockEntity> BlockEntityTicker<T> getTicker(
            Level level,
            BlockState state,
            BlockEntityType<T> type
    ) {
        return ProxyTickers.forClientBlockEntity(type);
    }

    /**
     * Returns the horizontal yaw derived from the block facing property.
     *
     * @param state block state with or without a horizontal facing property
     * @return yaw in degrees, or zero when no facing property is present
     */
    public static float facingYaw(BlockState state) {
        return ProxyModelBlock.facingYaw(state);
    }
}

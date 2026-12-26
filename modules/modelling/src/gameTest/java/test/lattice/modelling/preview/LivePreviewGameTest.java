package test.lattice.modelling.preview;

import cn.kycraft.lattice.rendering.models.mc.preview.LivePreviewBlock;
import cn.kycraft.lattice.rendering.models.mc.preview.LivePreviewBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.preview.LivePreviewRegistrar;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.gametest.GameTestHolder;

/** Server-side game tests for preview block registration, bounds, drops and persistence. */
@GameTestHolder
public final class LivePreviewGameTest {
    private static final ResourceLocation PREVIEW_ID = ResourceLocation.parse("lattice:lattice_preview");

    private LivePreviewGameTest() {
    }

    private static Block previewBlock(GameTestHelper helper) {
        Block block = BuiltInRegistries.BLOCK.get(PREVIEW_ID);
        if (block == Blocks.AIR) {
            helper.fail(PREVIEW_ID + " not registered");
        }
        return block;
    }

    @GameTest(template = "empty", templateNamespace = "lattice", timeoutTicks = 60)
    public static void registeredWithoutItemLootAndWithFullShape(GameTestHelper helper) {
        Block block = previewBlock(helper);
        if (!(block instanceof LivePreviewBlock)) {
            helper.fail("expected LivePreviewBlock, got " + block.getClass().getName());
        }
        if (BuiltInRegistries.ITEM.get(PREVIEW_ID) != Items.AIR) {
            helper.fail("preview block must not have a registered BlockItem");
        }
        if (block.asItem() != Items.AIR) {
            helper.fail("preview block asItem() must be air");
        }
        if (!BuiltInLootTables.EMPTY.equals(block.getLootTable())) {
            helper.fail("preview block must use noLootTable (EMPTY), got " + block.getLootTable());
        }

        BlockState state = block.defaultBlockState();
        if (!state.hasProperty(LivePreviewBlock.FACING)
                || state.getValue(LivePreviewBlock.FACING) != Direction.NORTH) {
            helper.fail("preview block must default to north-facing HORIZONTAL_FACING");
        }
        BlockPos absolute = helper.absolutePos(new BlockPos(1, 1, 1));
        VoxelShape shape = state.getShape(helper.getLevel(), absolute);
        VoxelShape collision = state.getCollisionShape(helper.getLevel(), absolute);
        for (VoxelShape tested : new VoxelShape[]{shape, collision}) {
            if (tested.isEmpty()) {
                helper.fail("preview block must have a full shape/collision box");
            }
            AABB bounds = tested.bounds();
            if (bounds.minX != 0 || bounds.minY != 0 || bounds.minZ != 0
                    || bounds.maxX != 1 || bounds.maxY != 1 || bounds.maxZ != 1) {
                helper.fail("preview block shape must be a full cube, got " + bounds);
            }
        }
        if (state.getRenderShape() != net.minecraft.world.level.block.RenderShape.ENTITYBLOCK_ANIMATED) {
            helper.fail("preview block must render through ENTITYBLOCK_ANIMATED");
        }

        Player survival = helper.makeMockPlayer(GameType.SURVIVAL);
        if (state.getDestroyProgress(survival, helper.getLevel(), absolute) != 0.0F) {
            helper.fail("survival players must have zero destroy progress");
        }
        Player creative = helper.makeMockPlayer(GameType.CREATIVE);
        if (!(state.getDestroyProgress(creative, helper.getLevel(), absolute) > 0.0F)) {
            helper.fail("creative players must keep positive destroy progress");
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = "lattice", timeoutTicks = 80)
    public static void persistedModelRoundTripsAndRemovalReleasesBlockEntity(GameTestHelper helper) {
        BlockPos relative = new BlockPos(1, 1, 1);
        BlockPos absolute = helper.absolutePos(relative);
        Block block = previewBlock(helper);
        helper.setBlock(relative, block);
        BlockEntity entity = helper.getBlockEntity(relative);
        if (!(entity instanceof LivePreviewBlockEntity preview)) {
            helper.fail("expected LivePreviewBlockEntity, got " + (entity == null ? "null" : entity.getClass().getName()));
            return;
        }
        if (!LivePreviewBlockEntity.DEFAULT_MODEL.equals(preview.model())) {
            helper.fail("default preview model mismatch: " + preview.model());
        }
        if (!LivePreviewBlockEntity.DEFAULT_DISPLAY_NAME.equals(preview.displayName())) {
            helper.fail("default display name mismatch: " + preview.displayName());
        }

        ResourceLocation custom = ResourceLocation.parse("lattice_live:models/dfh2_cab.bbmodel");
        preview.setModel(custom, "dfh2_cab", "named");
        preview.setYawOffset(15.0F);

        CompoundTag saved = preview.saveWithoutMetadata(helper.getLevel().registryAccess());
        if (!custom.toString().equals(saved.getString(LivePreviewBlockEntity.TAG_MODEL))) {
            helper.fail("saved model mismatch: " + saved);
        }
        if (!"dfh2_cab".equals(saved.getString(LivePreviewBlockEntity.TAG_DISPLAY_NAME))) {
            helper.fail("saved display_name mismatch: " + saved);
        }
        if (saved.getFloat(LivePreviewBlockEntity.TAG_YAW_OFFSET) != 15.0F) {
            helper.fail("saved yaw_offset mismatch: " + saved);
        }
        if (!"named".equals(saved.getString(LivePreviewBlockEntity.TAG_SOURCE))) {
            helper.fail("saved source mismatch: " + saved);
        }

        BlockState state = helper.getBlockState(relative);
        LivePreviewBlockEntity restored = new LivePreviewBlockEntity(
                LivePreviewRegistrar.blockEntityType(), absolute, state);
        restored.loadWithComponents(saved, helper.getLevel().registryAccess());
        if (!custom.equals(restored.model())
                || !"dfh2_cab".equals(restored.displayName())
                || restored.yawOffset() != 15.0F
                || !"named".equals(restored.source())) {
            helper.fail("NBT round-trip mismatch for restored preview block entity");
        }
        CompoundTag updateTag = preview.getUpdateTag(helper.getLevel().registryAccess());
        if (!custom.toString().equals(updateTag.getString(LivePreviewBlockEntity.TAG_MODEL))) {
            helper.fail("update tag missing model: " + updateTag);
        }

        if (!Block.getDrops(state, helper.getLevel(), absolute, preview).isEmpty()) {
            helper.fail("preview block must not produce drops");
        }
        Player creative = helper.makeMockPlayer(GameType.CREATIVE);
        block.playerDestroy(helper.getLevel(), creative, absolute, state, preview, ItemStack.EMPTY);
        AABB nearby = new AABB(absolute).inflate(2.0);
        if (!helper.getLevel().getEntitiesOfClass(ItemEntity.class, nearby).isEmpty()) {
            helper.fail("destroying preview block must not spawn item entities");
        }

        helper.setBlock(relative, Blocks.AIR);
        if (helper.getLevel().getBlockEntity(absolute) != null) {
            helper.fail("preview block entity still exists after removal");
        }
        if (!preview.isRemoved()) {
            helper.fail("preview block entity was not marked removed");
        }
        helper.succeed();
    }
}

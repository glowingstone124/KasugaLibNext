package test.lattice.create.train;

import cn.kycraft.lattice.create.interaction.CarriagePartPicker;
import com.simibubi.create.content.contraptions.ContraptionHandler;
import com.simibubi.create.content.trains.entity.CarriageContraption;
import com.simibubi.create.content.trains.entity.CarriageContraptionEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.lang.ref.WeakReference;
import java.util.UUID;

/** Checks both broad-phase selection and the local hit on a server-side Create carriage. */
public final class CarriagePartPickerGameTest {
    private static final BlockPos END = new BlockPos(0, 0, 48);

    private static void aim(Player player, Vec3 point, double distance) {
        player.setPos(point.x, point.y - player.getEyeHeight(), point.z - distance);
        player.setYRot(0);
        player.setXRot(0);
        player.setOldPosAndRot();
    }

    private static boolean picks(Player player, CarriageContraptionEntity entity, BlockPos part, float partial) {
        var hit = CarriagePartPicker.pick(player, partial, (car, structure, ray) -> {
            if (car == entity) ray.box(part, "socket", new AABB(part));
        });
        return hit != null && hit.entity() == entity && hit.owner().equals(part);
    }

    /**
     * Exercise a straight body, a turn and a grade at the same interaction range.
     *
     * @param helper isolated server test scene
     */
    @GameTest(templateNamespace = "lattice", template = "empty")
    public static void longCarriageEnds(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = helper.makeMockPlayer(GameType.SURVIVAL);
        var body = new CarriageContraption(Direction.SOUTH);
        body.anchor = helper.absolutePos(BlockPos.ZERO).above(24);
        body.bounds = new AABB(0, 0, 0, 1, 1, 49);
        body.getBlocks().put(END, new StructureBlockInfo(END, Blocks.IRON_BLOCK.defaultBlockState(), null));
        var entity = CarriageContraptionEntity.create(level, body);
        entity.trainId = UUID.randomUUID();
        var pivot = body.anchor.getCenter();
        entity.setPos(pivot.x, pivot.y, pivot.z);
        entity.setOldPosAndRot();
        var loaded = ContraptionHandler.loadedContraptions.get(level);
        try {
            helper.assertTrue(level.addFreshEntity(entity), "Spawn a carriage in the test level");
            loaded.put(entity.getId(), new WeakReference<>(entity));
            var part = END.getCenter();
            aim(player, entity.toGlobalVector(part, 1), 3);
            var eye = player.getEyePosition(1);
            var query = new AABB(eye, eye.add(0, 0, player.blockInteractionRange())).inflate(2);
            helper.assertTrue(!level.getEntitiesOfClass(CarriageContraptionEntity.class, query).contains(entity),
                    "The far end must be outside the pivot section search");
            helper.assertTrue(picks(player, entity, END, 1), "Straight end");
            var blocker = BlockPos.containing(entity.toLocalVector(eye.add(0, 0, 1.5), 1));
            body.getBlocks().put(blocker, new StructureBlockInfo(blocker, Blocks.STONE.defaultBlockState(), null));
            helper.assertTrue(!picks(player, entity, END, 1), "A solid carriage wall occludes the part");
            body.getBlocks().remove(blocker);

            entity.yaw += 90;
            for (float partial : new float[] {0.5f, 1}) {
                var target = entity.toGlobalVector(part, partial);
                aim(player, target, 3);
                helper.assertTrue(!entity.getBoundingBox().inflate(3).contains(target), "Turn leaves translated bounds");
                helper.assertTrue(picks(player, entity, END, partial), "Rotated end at " + partial);
            }

            // Station assembly expands horizontal bounds, retaining the original height.
            body.expandBoundsAroundAxis(Direction.Axis.Y);
            entity.pitch = 15;
            entity.setPos(pivot.x, pivot.y, pivot.z);
            var uphill = entity.toGlobalVector(part, 1);
            helper.assertTrue(!entity.getBoundingBox().inflate(3).contains(uphill), "Grade leaves translated bounds");
            aim(player, uphill, 3);
            helper.assertTrue(picks(player, entity, END, 1), "Pitched end");
            aim(player, uphill, 9);
            helper.assertTrue(!picks(player, entity, END, 1), "Reach is unchanged");
            aim(player, uphill, 3);
            entity.discard();
            helper.assertTrue(!picks(player, entity, END, 1), "Removed carriage");
        } finally {
            loaded.remove(entity.getId());
            if (!entity.isRemoved()) entity.discard();
        }
        helper.succeed();
    }
}

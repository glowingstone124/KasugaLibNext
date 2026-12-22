package cn.kycraft.lattice.rendering.models.mc.preview;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Authoritative server-side handler for preview placement, removal and clearing payloads.
 *
 * <p>Every operation re-checks the local-singleplayer gate, creative mode and world command
 * permission. Requests arriving on dedicated servers, published LAN worlds or without the
 * required permissions are rejected with a readable message and do not modify the world.
 */
final class LivePreviewServer {
    private static final int MAX_REMOVE_RADIUS = 32;
    private static final int MAX_CLEAR_RADIUS = 64;

    private LivePreviewServer() {
    }

    static void place(ServerPlayer player, PreviewPlacePayload payload) {
        if (!allowed(player)) {
            return;
        }
        ResourceLocation model = payload.model();
        if (!validModelId(model)) {
            reject(player, "无效的预览模型资源：" + model);
            return;
        }
        ServerLevel level = player.serverLevel();
        BlockPos feet = BlockPos.containing(player.position());
        BlockPos target;
        if (isReplaceable(level, feet)) {
            target = feet;
        } else {
            BlockPos front = feet.relative(player.getDirection());
            if (!isReplaceable(level, front)) {
                reject(player, "无法放置预览方块：脚下与前方一格均被占用");
                return;
            }
            target = front;
        }
        BlockState state = LivePreviewRegistrar.block().defaultBlockState()
                .setValue(LivePreviewBlock.FACING, player.getDirection().getOpposite());
        if (!level.setBlock(target, state, Block.UPDATE_ALL)) {
            reject(player, "无法放置预览方块：目标位置不可替换");
            return;
        }
        if (!(level.getBlockEntity(target) instanceof LivePreviewBlockEntity preview)) {
            level.setBlock(target, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            reject(player, "无法创建预览方块实体");
            return;
        }
        String displayName = payload.displayName().isBlank()
                ? displayNameFor(model)
                : payload.displayName();
        preview.setModel(model, displayName, inferSource(model, displayName));
        preview.setChanged();
        level.sendBlockUpdated(target, state, state, Block.UPDATE_ALL);
        String message = "已放置预览方块 " + displayName + "（" + model + "）";
        if (!displayName.equals("preview") || !model.equals(LivePreviewBlockEntity.DEFAULT_MODEL)) {
            if (!LivePreviewIndex.resourceIds().contains(model.toString())) {
                message += "；该模型尚未出现在预览资源包中，发布后将自动挂载";
            }
        }
        player.displayClientMessage(Component.literal(message), false);
    }

    static void remove(ServerPlayer player, PreviewRemovePayload payload) {
        if (!allowed(player)) {
            return;
        }
        ServerLevel level = player.serverLevel();
        BlockPos target = payload.pos();
        if (target != null) {
            if (!level.isInWorldBounds(target)) {
                target = null;
            } else if (!(level.getBlockState(target).getBlock() instanceof LivePreviewBlock)) {
                target = null;
            }
        }
        if (target == null) {
            int radius = clampRemoveRadius(payload.radius());
            target = nearestPreview(level, player, radius);
        }
        if (target == null) {
            reject(player, "附近没有可移除的预览方块");
            return;
        }
        String detail = describe(level, target);
        level.setBlock(target, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        player.displayClientMessage(Component.literal(
                "已移除预览方块" + (detail.isEmpty() ? "" : " " + detail)
                        + "（" + target.toShortString() + "）"), false);
    }

    static void clear(ServerPlayer player, PreviewClearPayload payload) {
        if (!allowed(player)) {
            return;
        }
        int radius = payload.radius();
        if (!validClearRadius(radius)) {
            reject(player, clearRadiusMessage());
            return;
        }
        ServerLevel level = player.serverLevel();
        BlockPos center = player.blockPosition();
        long radiusSquared = (long) radius * radius;
        int removed = 0;
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -radius, -radius),
                center.offset(radius, radius, radius))) {
            if (pos.distSqr(center) > radiusSquared) {
                continue;
            }
            if (!(level.getBlockState(pos).getBlock() instanceof LivePreviewBlock)) {
                continue;
            }
            BlockPos immutable = pos.immutable();
            level.setBlock(immutable, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            removed++;
        }
        if (removed == 0) {
            player.displayClientMessage(Component.literal(
                    "在 " + radius + " 格半径内没有找到预览方块"), false);
        } else {
            player.displayClientMessage(Component.literal(
                    "已清除 " + removed + " 个预览方块（半径 " + radius + "）"), false);
        }
    }

    static boolean allowed(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        String rejection = permissionRejection(
                LocalPreviewGate.isLocalSingleplayerServer(server),
                player.isCreative(),
                server != null && server.getWorldData().isAllowCommands());
        if (rejection != null) {
            reject(player, rejection);
            return false;
        }
        return true;
    }

    static @Nullable String permissionRejection(
            boolean localSingleplayerServer,
            boolean creative,
            boolean allowCommands
    ) {
        if (!localSingleplayerServer) {
            return LocalPreviewGate.MULTIPLAYER_DISABLED_MESSAGE;
        }
        if (!LocalPreviewGate.canEditPreview(true, creative, allowCommands)) {
            return LocalPreviewGate.EDIT_PERMISSION_MESSAGE;
        }
        return null;
    }

    static int clampRemoveRadius(int radius) {
        return Math.clamp(radius, 1, MAX_REMOVE_RADIUS);
    }

    static boolean validClearRadius(int radius) {
        return radius >= 1 && radius <= MAX_CLEAR_RADIUS;
    }

    static String clearRadiusMessage() {
        return "清除半径必须在 1–" + MAX_CLEAR_RADIUS + " 之间";
    }

    private static @Nullable BlockPos nearestPreview(ServerLevel level, ServerPlayer player, int radius) {
        BlockPos center = player.blockPosition();
        long radiusSquared = (long) radius * radius;
        BlockPos nearest = null;
        double nearestDistance = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -radius, -radius),
                center.offset(radius, radius, radius))) {
            if (!(level.getBlockState(pos).getBlock() instanceof LivePreviewBlock)) {
                continue;
            }
            double distance = pos.distSqr(center);
            if (distance <= radiusSquared && distance < nearestDistance) {
                nearestDistance = distance;
                nearest = pos.immutable();
            }
        }
        return nearest;
    }

    private static String describe(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof LivePreviewBlockEntity preview) {
            return preview.displayName() + "（" + preview.model() + "）";
        }
        return "";
    }

    private static boolean isReplaceable(ServerLevel level, BlockPos pos) {
        if (!level.isInWorldBounds(pos)) {
            return false;
        }
        return level.getBlockState(pos).canBeReplaced();
    }

    static boolean validModelId(ResourceLocation model) {
        String path = model.getPath();
        if (!(path.endsWith(".bbmodel") || path.endsWith(".json"))) {
            return false;
        }
        return !path.contains("..") && !path.startsWith("/");
    }

    static String inferSource(ResourceLocation model, String displayName) {
        if (model.equals(LivePreviewBlockEntity.DEFAULT_MODEL) && "preview".equals(displayName)) {
            return "default";
        }
        if ("lattice_live".equals(model.getNamespace())
                && model.getPath().equals("models/" + displayName + ".bbmodel")) {
            return "named";
        }
        return "manual";
    }

    static String displayNameFor(ResourceLocation model) {
        String path = model.getPath();
        int slash = path.lastIndexOf('/');
        String name = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static void reject(ServerPlayer player, String message) {
        player.displayClientMessage(Component.literal(message).withStyle(ChatFormatting.RED), false);
    }
}

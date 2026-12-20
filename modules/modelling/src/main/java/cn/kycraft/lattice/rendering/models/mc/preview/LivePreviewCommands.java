package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.Lattice;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Client commands for the live preview block: {@code /lattice_preview place [name|resource]},
 * {@code remove}, {@code clear [radius]} and {@code status}.
 *
 * <p>The command tree is registered only in a private local singleplayer world. Place, remove
 * and clear pre-check creative mode and world command permission for immediate feedback, then
 * send a payload to the authoritative server handler. {@code status} is read-only.
 */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class LivePreviewCommands {
    private static final int DEFAULT_CLEAR_RADIUS = 32;
    private static final int MAX_CLEAR_RADIUS = 64;
    private static final int STATUS_RADIUS = 16;
    private static final int STATUS_LIMIT = 8;

    private LivePreviewCommands() {
    }

    /**
     * Registers the client-side preview command tree during client command setup.
     *
     * @param event client command registration event
     */
    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lattice_preview")
                .requires(source -> LocalPreviewGate.isLocalSingleplayer())
                .then(Commands.literal("place")
                        .executes(context -> place(context.getSource(), null))
                        .then(Commands.argument("model", StringArgumentType.greedyString())
                                .suggests((context, builder) ->
                                        SharedSuggestionProvider.suggest(LivePreviewIndex.projectNames(), builder))
                                .executes(context -> place(context.getSource(),
                                        StringArgumentType.getString(context, "model")))))
                .then(Commands.literal("remove")
                        .executes(context -> remove(context.getSource())))
                .then(Commands.literal("clear")
                        .executes(context -> clear(context.getSource(), DEFAULT_CLEAR_RADIUS))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(1, MAX_CLEAR_RADIUS))
                                .suggests((context, builder) ->
                                        SharedSuggestionProvider.suggest(new String[]{"32"}, builder))
                                .executes(context -> clear(context.getSource(),
                                        IntegerArgumentType.getInteger(context, "radius")))))
                .then(Commands.literal("status")
                        .executes(context -> status(context.getSource()))));
    }

    /**
     * Client input guard invoked before a command is sent to the server. Refuses gated command
     * roots outside private local singleplayer with a readable local message so the unknown
     * command never leaks to a remote server.
     *
     * @param command raw command without a leading slash
     * @return true when the command was refused and must not be sent
     */
    public static boolean guardClientCommand(String command) {
        Minecraft mc = Minecraft.getInstance();
        return guardClientCommand(command, LocalPreviewGate.isLocalSingleplayer(), rejection -> {
            Component message = Component.literal(rejection).withStyle(ChatFormatting.RED);
            if (mc.player != null) {
                mc.player.displayClientMessage(message, false);
            } else if (mc.gui != null) {
                mc.gui.getChat().addMessage(message);
            }
        });
    }

    static boolean guardClientCommand(
            String command,
            boolean localSingleplayer,
            java.util.function.Consumer<String> refusalSink
    ) {
        String rejection = LocalPreviewGate.commandRejection(command, localSingleplayer);
        if (rejection == null) {
            return false;
        }
        refusalSink.accept(rejection);
        return true;
    }

    private static int place(CommandSourceStack source, @Nullable String argument) {
        LocalPlayer player = Minecraft.getInstance().player;
        String rejection = LocalPreviewGate.clientEditRejection();
        if (rejection != null) {
            return reject(source, rejection);
        }
        if (player == null || player.connection == null) {
            return reject(source, "当前没有可用的玩家连接");
        }
        LivePreviewIndex.ResolvedModel resolved;
        try {
            resolved = LivePreviewIndex.resolve(argument);
        } catch (IllegalArgumentException failure) {
            return reject(source, failure.getMessage());
        }
        if (!ensureChannel(source, player, PreviewPlacePayload.ID)) {
            return 0;
        }
        PacketDistributor.sendToServer(new PreviewPlacePayload(resolved.model(), resolved.displayName()));
        return 1;
    }

    private static int remove(CommandSourceStack source) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        String rejection = LocalPreviewGate.clientEditRejection();
        if (rejection != null) {
            return reject(source, rejection);
        }
        if (player == null || player.connection == null || mc.level == null) {
            return reject(source, "当前没有可用的玩家连接");
        }
        if (!ensureChannel(source, player, PreviewRemovePayload.ID)) {
            return 0;
        }
        BlockPos target = aimedPreview(mc);
        PacketDistributor.sendToServer(new PreviewRemovePayload(target, 16));
        return 1;
    }

    private static int clear(CommandSourceStack source, int radius) {
        LocalPlayer player = Minecraft.getInstance().player;
        String rejection = LocalPreviewGate.clientEditRejection();
        if (rejection != null) {
            return reject(source, rejection);
        }
        if (player == null || player.connection == null) {
            return reject(source, "当前没有可用的玩家连接");
        }
        if (radius < 1 || radius > MAX_CLEAR_RADIUS) {
            return reject(source, "清除半径必须在 1–" + MAX_CLEAR_RADIUS + " 之间");
        }
        if (!ensureChannel(source, player, PreviewClearPayload.ID)) {
            return 0;
        }
        PacketDistributor.sendToServer(new PreviewClearPayload(radius));
        return 1;
    }

    private static int status(CommandSourceStack source) {
        if (!LocalPreviewGate.isLocalSingleplayer()) {
            return reject(source, LocalPreviewGate.MULTIPLAYER_DISABLED_MESSAGE);
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            source.sendSuccess(() -> Component.literal("当前不在世界内"), false);
            return 1;
        }
        BlockPos target = aimedPreview(mc);
        List<String> lines = new ArrayList<>();
        if (target != null) {
            lines.add(describeBlock(mc, target, "准星"));
        } else {
            List<BlockPos> positions = nearbyPreviewBlocks(mc, STATUS_RADIUS);
            if (positions.isEmpty()) {
                lines.add("准星与附近 " + STATUS_RADIUS + " 格内没有预览方块");
            } else {
                for (int index = 0; index < Math.min(positions.size(), STATUS_LIMIT); index++) {
                    lines.add(describeBlock(mc, positions.get(index), "附近"));
                }
                if (positions.size() > STATUS_LIMIT) {
                    lines.add("附近还有 " + (positions.size() - STATUS_LIMIT) + " 个预览方块未列出");
                }
            }
        }
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return 1;
    }

    /**
     * Builds a one-line summary of nearby preview blocks for {@code /lattice_models live status}.
     *
     * @return readable preview block summary
     */
    public static String previewSummary() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) {
            return "预览方块：当前不在世界";
        }
        Set<BlockPos> positions = new LinkedHashSet<>();
        BlockPos aimed = aimedPreview(mc);
        if (aimed != null) {
            positions.add(aimed);
        }
        positions.addAll(nearbyPreviewBlocks(mc, STATUS_RADIUS));
        int mounted = 0;
        for (BlockPos pos : positions) {
            if (mc.level.getBlockEntity(pos) instanceof LivePreviewBlockEntity preview
                    && preview.isModelMounted()) {
                mounted++;
            }
        }
        return "预览方块（准星与附近 " + STATUS_RADIUS + " 格）：" + positions.size()
                + " 个，已挂载 " + mounted + " 个";
    }

    private static String describeBlock(Minecraft mc, BlockPos pos, String scope) {
        BlockEntity entity = mc.level == null ? null : mc.level.getBlockEntity(pos);
        if (!(entity instanceof LivePreviewBlockEntity preview)) {
            return "预览方块（" + scope + "）" + pos.toShortString() + "：方块实体未加载";
        }
        return "预览方块（" + scope + "）" + pos.toShortString()
                + "：model=" + preview.model()
                + "，display_name=" + preview.displayName()
                + "，状态=" + (preview.isModelMounted() ? "已挂载" : "等待模型发布/未挂载");
    }

    private static @Nullable BlockPos aimedPreview(Minecraft mc) {
        if (mc.level == null || !(mc.hitResult instanceof BlockHitResult hit)) {
            return null;
        }
        BlockPos pos = hit.getBlockPos();
        return mc.level.getBlockState(pos).getBlock() instanceof LivePreviewBlock ? pos.immutable() : null;
    }

    static List<BlockPos> nearbyPreviewBlocks(Minecraft mc, int radius) {
        List<BlockPos> found = new ArrayList<>();
        if (mc.level == null || mc.player == null) {
            return found;
        }
        BlockPos center = mc.player.blockPosition();
        long radiusSquared = (long) radius * radius;
        for (BlockPos pos : BlockPos.betweenClosed(
                center.offset(-radius, -radius, -radius),
                center.offset(radius, radius, radius))) {
            if (!(mc.level.getBlockState(pos).getBlock() instanceof LivePreviewBlock)) {
                continue;
            }
            if (pos.distSqr(center) <= radiusSquared) {
                found.add(pos.immutable());
            }
        }
        found.sort(Comparator.comparingDouble(pos -> pos.distSqr(center)));
        return found;
    }

    private static boolean ensureChannel(CommandSourceStack source, LocalPlayer player, net.minecraft.resources.ResourceLocation channel) {
        if (!NetworkRegistry.hasChannel(player.connection, channel)) {
            reject(source, "服务端未注册预览通道");
            return false;
        }
        return true;
    }

    private static int reject(CommandSourceStack source, String message) {
        source.sendFailure(Component.literal(message));
        return 0;
    }
}

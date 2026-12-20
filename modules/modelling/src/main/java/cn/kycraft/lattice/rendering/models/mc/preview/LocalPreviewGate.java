package cn.kycraft.lattice.rendering.models.mc.preview;

import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

/**
 * Shared local-singleplayer permission gate for live sync and preview commands.
 *
 * <p>These commands are available only in a private local singleplayer world: the client must own
 * an integrated server that is not published to LAN, and edit operations additionally require a
 * creative player in a world where commands are allowed. The pure predicate overloads hold the
 * full decision matrix and are safe to call from unit tests.
 */
public final class LocalPreviewGate {
    /**
     * Refusal shown when a sync or preview operation is attempted outside a private local
     * singleplayer world.
     */
    public static final String MULTIPLAYER_DISABLED_MESSAGE =
            "多人模式下已禁用 Lattice 同步/预览命令；请使用单人本地存档（并开启允许命令）";

    /** Refusal shown when the command root itself is blocked on the client. */
    public static final String MULTIPLAYER_SYNC_DISABLED_MESSAGE =
            "多人模式下已禁用 Lattice 同步命令；请使用单人本地存档（并开启允许命令）";

    /** Refusal shown when the preview command root is blocked on the client. */
    public static final String MULTIPLAYER_PREVIEW_DISABLED_MESSAGE =
            "多人模式下已禁用 Lattice 预览命令；请使用单人本地存档（并开启允许命令）";

    /** Refusal shown when the edit permission prerequisites are not met. */
    public static final String EDIT_PERMISSION_MESSAGE =
            "预览方块命令仅在单人本地世界、创造模式且允许命令时可用";

    private LocalPreviewGate() {
    }

    /**
     * Pure client-side gate decision.
     *
     * @param hasSingleplayerServer whether the client reports a singleplayer server
     * @param serverPresent whether the integrated server instance is available
     * @param published whether the integrated server is published to LAN
     * @return true only for an unpublished local integrated server
     */
    public static boolean isLocalSingleplayer(
            boolean hasSingleplayerServer,
            boolean serverPresent,
            boolean published
    ) {
        return hasSingleplayerServer && serverPresent && !published;
    }

    /**
     * Returns whether the current client is in a private local singleplayer world.
     *
     * @return true when the integrated server is present and not published to LAN
     */
    public static boolean isLocalSingleplayer() {
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer server = mc.getSingleplayerServer();
        return isLocalSingleplayer(
                mc.hasSingleplayerServer(),
                server != null,
                server != null && server.isPublished()
        );
    }

    /**
     * Pure server-side gate decision.
     *
     * @param integratedServer whether the server is an integrated singleplayer server
     * @param published whether that server is published to LAN
     * @return true only for an unpublished integrated server
     */
    public static boolean isLocalSingleplayerServer(boolean integratedServer, boolean published) {
        return integratedServer && !published;
    }

    /**
     * Returns whether the given server is a private integrated singleplayer server. Dedicated
     * servers and published LAN worlds are rejected.
     *
     * @param server server to test, possibly {@code null}
     * @return true when the server is an unpublished {@link IntegratedServer}
     */
    public static boolean isLocalSingleplayerServer(@Nullable MinecraftServer server) {
        return server instanceof IntegratedServer integrated
                && isLocalSingleplayerServer(true, integrated.isPublished());
    }

    /**
     * Pure edit permission decision for preview placement, removal and clearing.
     *
     * @param localSingleplayerServer whether the server passed the local singleplayer gate
     * @param creative whether the executing player is in creative mode
     * @param allowCommands whether the world allows commands
     * @return true only when all three prerequisites hold
     */
    public static boolean canEditPreview(
            boolean localSingleplayerServer,
            boolean creative,
            boolean allowCommands
    ) {
        return localSingleplayerServer && creative && allowCommands;
    }

    /**
     * Client-side precheck used for immediate feedback from preview edit commands.
     *
     * @return {@code null} when editing is locally allowed, or a readable refusal message
     */
    public static @Nullable String clientEditRejection() {
        if (!isLocalSingleplayer()) {
            return MULTIPLAYER_DISABLED_MESSAGE;
        }
        Minecraft mc = Minecraft.getInstance();
        IntegratedServer server = mc.getSingleplayerServer();
        Player player = mc.player;
        if (player == null || server == null
                || !canEditPreview(true, player.isCreative(), server.getWorldData().isAllowCommands())) {
            return EDIT_PERMISSION_MESSAGE;
        }
        return null;
    }

    /**
     * Identifies whether a client command input belongs to a gated command root.
     *
     * @param input raw chat input, optionally beginning with {@code /}
     * @return the gated root name ({@code lattice_models} or {@code lattice_preview}), or
     *         {@code null} for any other input
     */
    public static @Nullable String guardedRoot(String input) {
        if (input == null) {
            return null;
        }
        int index = 0;
        while (index < input.length() && (input.charAt(index) == '/' || Character.isWhitespace(input.charAt(index)))) {
            index++;
        }
        int end = index;
        while (end < input.length() && !Character.isWhitespace(input.charAt(end))) {
            end++;
        }
        String root = input.substring(index, end);
        return switch (root) {
            case "lattice_models", "lattice_preview" -> root;
            default -> null;
        };
    }

    /**
     * Returns the readable refusal for a gated client command input in the current context.
     *
     * @param input raw chat input
     * @return a refusal message when the input targets a gated root outside local singleplayer,
     *         otherwise {@code null}
     */
    public static @Nullable String commandRejection(String input) {
        return commandRejection(input, isLocalSingleplayer());
    }

    /**
     * Pure command guard decision for the given gate result.
     *
     * @param input raw chat input
     * @param localSingleplayer whether the client is in a private local singleplayer world
     * @return a refusal message when the input targets a gated root outside local singleplayer,
     *         otherwise {@code null}
     */
    public static @Nullable String commandRejection(String input, boolean localSingleplayer) {
        String root = guardedRoot(input);
        if (root == null || localSingleplayer) {
            return null;
        }
        return "lattice_models".equals(root)
                ? MULTIPLAYER_SYNC_DISABLED_MESSAGE
                : MULTIPLAYER_PREVIEW_DISABLED_MESSAGE;
    }
}

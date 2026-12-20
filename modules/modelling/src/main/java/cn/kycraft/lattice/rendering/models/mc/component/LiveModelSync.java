package cn.kycraft.lattice.rendering.models.mc.component;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.core.resource.ResourceSystem;
import cn.kycraft.lattice.core.vfs.VfsPath;
import cn.kycraft.lattice.core.vfs.VfsSubscription;
import cn.kycraft.lattice.core.vfs.VfsWriteTransaction;
import cn.kycraft.lattice.core.vfs.VirtualFileSystem;
import cn.kycraft.lattice.core.vfs.backend.DirectoryVfs;
import cn.kycraft.lattice.rendering.models.mc.preview.LivePreviewCommands;
import cn.kycraft.lattice.rendering.models.mc.preview.LivePreviewIndex;
import cn.kycraft.lattice.rendering.models.mc.preview.LocalPreviewGate;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Opt-in local development bridge. Watches the fixed preview pack's publication marker and can
 * optionally connect to the Blockbench plugin's local HTTP service for connection state and event
 * hints. Marker polling, 350ms debouncing, single-flight reloading and old manual-directory
 * compatibility remain local; plugin disconnect or failure never stops the local watcher.
 */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class LiveModelSync {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Default port used when {@code /lattice_models live start} omits the port argument. */
    public static final int DEFAULT_PORT = LivePluginLink.DEFAULT_PORT;
    /** Notice shown when leaving a world while automatic sync was active. */
    static final String LOGOUT_STOP_MESSAGE = "已离开世界，自动同步已停止";
    /** Notice shown when sync is stopped because the client is not in a private local singleplayer world. */
    static final String MULTIPLAYER_STOP_MESSAGE = "多人模式下已禁用 Lattice 同步，自动同步已停止";

    // Shared with the Blockbench plugin; the Lattice cutover changes both ends together.
    static final VfsPath LIVE_MOUNT_POINT = VfsPath.of("live/lattice_live");
    static final VfsPath PACK_MCMETA = VfsPath.of("pack.mcmeta");
    static final VfsPath SYNC_MARKER = VfsPath.of(".lattice-sync.json");
    static final VfsPath LIVE_MODELS_DIR = VfsPath.of("assets/lattice_live/models");
    static final VfsPath DEFAULT_MODEL_PATH = LIVE_MODELS_DIR.resolve("preview.bbmodel");
    static final VfsPath MODEL_PROXY_PATH = LIVE_MODELS_DIR.resolve("model_proxy.json");
    static final String DEFAULT_MODEL_RESOURCE = "lattice_live:models/preview.bbmodel";
    static final String EMPTY_PREVIEW_BBMODEL = """
            {
              "meta": {
                "format_version": "5.0",
                "model_format": "free",
                "box_uv": false
              },
              "name": "preview",
              "model_identifier": "preview",
              "resolution": {
                "width": 16,
                "height": 16
              },
              "elements": [],
              "outliner": [],
              "textures": []
            }
            """;

    private static final Object MESSAGE_LOCK = new Object();
    private static final LinkedHashSet<String> PENDING_MESSAGES = new LinkedHashSet<>();
    private static final int MAX_PENDING_MESSAGES = 16;

    private static volatile LiveModelSyncState state;
    private static volatile Path directory;
    private static volatile DirectoryVfs liveVfs;
    private static volatile VfsSubscription liveMount;
    private static volatile long nextPoll;
    private static volatile String lastError;
    private static volatile CompletableFuture<Void> reload;
    private static volatile long completedReloads;
    private static volatile LivePluginLink link;
    private static volatile int currentPort = DEFAULT_PORT;
    private static volatile String lastMarkerSignature;
    private static volatile boolean playerInWorld;
    private static volatile String clientLabel = "";

    private LiveModelSync() {}

    /**
     * Returns the live pack directory under the current game directory.
     *
     * @return {@code gameDirectory/resourcepacks/lattice_live}
     */
    public static Path directory() {
        return Minecraft.getInstance().gameDirectory.toPath()
                .toAbsolutePath()
                .normalize()
                .resolve("resourcepacks/lattice_live");
    }

    static DirectoryVfs openLiveVfs(Path root) throws IOException {
        Files.createDirectories(root);
        DirectoryVfs vfs = new DirectoryVfs("lattice-live-sync", root);
        try {
            if (!vfs.exists(PACK_MCMETA)) {
                try (VfsWriteTransaction tx = vfs.beginTransaction()) {
                    tx.putString(PACK_MCMETA,
                            "{\"pack\":{\"pack_format\":34,\"description\":\"Lattice Blockbench live preview\"}}");
                    tx.commit();
                }
            }
            return vfs;
        } catch (IOException | RuntimeException e) {
            vfs.close();
            throw e;
        }
    }

    /**
     * Ensures the live pack contains the default empty preview model and its manifest entry,
     * preserving all existing manifest entries and an existing preview file.
     *
     * @param vfs live pack file system
     * @throws IOException if the pack cannot be read or updated
     */
    static void ensurePackDefaults(VirtualFileSystem vfs) throws IOException {
        boolean writeModel = !vfs.isRegularFile(DEFAULT_MODEL_PATH);
        JsonObject manifest = new JsonObject();
        boolean manifestChanged = false;
        if (vfs.isRegularFile(MODEL_PROXY_PATH)) {
            try {
                JsonElement parsed = JsonParser.parseString(vfs.readString(MODEL_PROXY_PATH));
                if (parsed.isJsonObject()) {
                    manifest = parsed.getAsJsonObject();
                } else {
                    manifestChanged = true;
                }
            } catch (RuntimeException malformed) {
                manifest = new JsonObject();
                manifestChanged = true;
            }
        } else {
            manifestChanged = true;
        }
        JsonArray entries;
        if (manifest.has("lattice_live") && manifest.get("lattice_live").isJsonArray()) {
            entries = manifest.getAsJsonArray("lattice_live");
        } else {
            entries = new JsonArray();
            manifest.add("lattice_live", entries);
            manifestChanged = true;
        }
        boolean present = false;
        for (JsonElement entry : entries) {
            if (entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isString()) {
                String value = entry.getAsString();
                if ("models/preview.bbmodel".equals(value) || DEFAULT_MODEL_RESOURCE.equals(value)) {
                    present = true;
                    break;
                }
            }
        }
        if (!present) {
            entries.add("models/preview.bbmodel");
            manifestChanged = true;
        }
        if (writeModel || manifestChanged) {
            try (VfsWriteTransaction tx = vfs.beginTransaction()) {
                if (writeModel) {
                    tx.putString(DEFAULT_MODEL_PATH, EMPTY_PREVIEW_BBMODEL);
                }
                if (manifestChanged) {
                    tx.putString(MODEL_PROXY_PATH, manifest.toString());
                }
                tx.commit();
            }
        }
    }

    static DirectoryVfs liveVfs() {
        return liveVfs;
    }

    static @Nullable String pollMarker(VirtualFileSystem vfs, LiveModelSyncState syncState, long now) throws IOException {
        if (vfs.isRegularFile(SYNC_MARKER)) {
            if (vfs.stat(SYNC_MARKER).size() > 8192) throw new IOException("preview marker exceeds 8 KiB");
            String signature = vfs.readString(SYNC_MARKER);
            var json = JsonParser.parseString(signature).getAsJsonObject();
            if (!json.has("version") || json.get("version").getAsInt() != 1 || !json.has("generation"))
                throw new IOException("unsupported preview marker");
            syncState.observe(signature, now);
            return signature;
        }
        return null;
    }

    /**
     * Starts or restarts the automatic sync using the default plugin port.
     *
     * @throws IOException if the local world gate rejects the call or the local pack cannot mount
     */
    public static void start() throws IOException {
        start(DEFAULT_PORT);
    }

    /**
     * Starts automatic sync and connects the plugin link. The local live pack is always mounted
     * and watched even when the plugin at the supplied port is unreachable.
     *
     * @param port optional plugin port in [1024, 65535]
     * @throws IOException if the multiplayer gate rejects the call, the port is invalid, or the
     *                     local live pack cannot be mounted
     */
    public static void start(int port) throws IOException {
        try {
            LivePluginLink.requireValidPort(port);
        } catch (IllegalArgumentException invalidPort) {
            throw new IOException(invalidPort.getMessage(), invalidPort);
        }
        if (!LocalPreviewGate.isLocalSingleplayer()) {
            throw new IOException(LocalPreviewGate.MULTIPLAYER_DISABLED_MESSAGE);
        }
        if (state != null) {
            stopLink();
            currentPort = port;
            startLink(port);
            message("已切换连接端口为 " + port);
            return;
        }
        closeVfs();
        Minecraft mc = Minecraft.getInstance();
        directory = directory();
        try {
            liveVfs = openLiveVfs(directory);
            ensurePackDefaults(liveVfs);
            var repository = mc.getResourcePackRepository();
            repository.reload();
            if (!repository.getSelectedIds().contains("file/lattice_live") && !repository.addPack("file/lattice_live")) {
                closeVfs();
                throw new IOException("Cannot enable resourcepacks/lattice_live; check pack.mcmeta");
            }
            if (Lattice.isRunning()) {
                liveMount = Lattice.getBean(ResourceSystem.class)
                        .mountClientScoped(LIVE_MOUNT_POINT, liveVfs, true);
            }
        } catch (IOException | RuntimeException failure) {
            closeVfs();
            throw failure;
        }
        state = new LiveModelSyncState(350);
        lastError = null;
        lastMarkerSignature = null;
        nextPoll = 0;
        currentPort = port;
        playerInWorld = mc.player != null && mc.level != null;
        // The marker may not exist yet; mounting an empty preview pack still must take effect.
        state.observe("initial", System.nanoTime() / 1_000_000L - 350);
        LivePreviewIndex.refreshFromVfs(liveVfs);
        startLink(port);
        message("自动同步已开启：" + directory.toAbsolutePath() + "（端口 " + port + "）");
    }

    /**
     * Stops local polling, unmounts the live pack and disconnects the plugin link with a
     * best-effort asynchronous {@code /disconnect}. Any already running Minecraft reload finishes
     * under its own owner.
     */
    public static void stop() {
        stopLink();
        closeVfs();
        state = null;
        directory = null;
        lastError = null;
        lastMarkerSignature = null;
        playerInWorld = false;
        clientLabel = "";
        currentPort = DEFAULT_PORT;
    }

    private static void stopLink() {
        LivePluginLink old = link;
        link = null;
        if (old != null) {
            old.stop();
        }
    }

    private static void startLink(int port) {
        Minecraft mc = Minecraft.getInstance();
        Path gameDir = mc.gameDirectory.toPath().toAbsolutePath().normalize();
        Path packDir = directory.toAbsolutePath().normalize();
        String sessionId = UUID.randomUUID().toString();
        String label = clientLabel(mc);
        clientLabel = label;
        LivePluginLink.Config config = new LivePluginLink.Config(
                port,
                gameDir,
                packDir,
                ProcessHandle.current().pid(),
                sessionId,
                label,
                latticeVersion()
        );
        LivePluginLink.Listener listener = new LivePluginLink.Listener() {
            @Override
            public void onChatMessage(String message) {
                LiveModelSync.message(message);
            }

            @Override
            public void onPublish(String resource, String generation) {
                nextPoll = 0;
                DirectoryVfs vfs = liveVfs;
                if (vfs != null) {
                    LivePreviewIndex.refreshFromVfs(vfs);
                }
            }
        };
        ensureShutdownHook();
        LivePluginLink created = new LivePluginLink(
                config,
                LiveModelSync::statusReport,
                mc::execute,
                listener
        );
        link = created;
        created.start();
    }

    private static volatile boolean shutdownHookRegistered;

    private static void ensureShutdownHook() {
        if (shutdownHookRegistered) {
            return;
        }
        synchronized (LiveModelSync.class) {
            if (shutdownHookRegistered) {
                return;
            }
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                LivePluginLink current = link;
                if (current != null) {
                    current.disconnectForShutdown();
                }
            }, "lattice-live-disconnect"));
            shutdownHookRegistered = true;
        }
    }

    private static String clientLabel(Minecraft mc) {
        String player = mc.player != null ? mc.player.getGameProfile().getName() : "client";
        if (mc.getSingleplayerServer() == null) {
            return player;
        }
        String world = mc.getSingleplayerServer().getWorldData().getLevelName();
        return world == null || world.isBlank() ? player : player + " · " + world;
    }

    private static String latticeVersion() {
        try {
            return ModList.get().getModContainerById(Lattice.MODID)
                    .map(container -> container.getModInfo().getVersion().toString())
                    .orElse("dev");
        } catch (RuntimeException unavailable) {
            return "dev";
        }
    }

    private static LivePluginLink.StatusReport statusReport() {
        return new LivePluginLink.StatusReport(
                playerInWorld,
                enabled(),
                markerGeneration(lastMarkerSignature),
                completedReloads,
                lastError
        );
    }

    private static @Nullable String markerGeneration(@Nullable String signature) {
        if (signature == null) {
            return null;
        }
        try {
            JsonElement parsed = JsonParser.parseString(signature);
            if (parsed.isJsonObject()) {
                JsonElement generation = parsed.getAsJsonObject().get("generation");
                if (generation == null || generation.isJsonNull()) {
                    return null;
                }
                return generation.isJsonPrimitive()
                        ? generation.getAsString()
                        : generation.toString();
            }
        } catch (RuntimeException ignored) {
            // Malformed markers are reported by pollMarker.
        }
        return null;
    }

    private static void closeVfs() {
        if (liveMount != null) {
            liveMount.close();
            liveMount = null;
        }
        if (liveVfs != null) {
            liveVfs.close();
            liveVfs = null;
        }
    }

    /**
     * Returns whether local sync is active.
     *
     * @return true after {@link #start()} until {@link #stop()} or a multiplayer gate stop
     */
    public static boolean enabled() { return state != null; }

    /**
     * Returns the current plugin port.
     *
     * @return configured port in [1024, 65535]
     */
    public static int currentPort() { return currentPort; }

    /**
     * Returns how many automatic reloads have completed.
     *
     * @return completed reload count
     */
    public static long completedReloads() { return completedReloads; }

    /**
     * Returns the in-flight resource reload future, if any.
     *
     * @return current reload future, or null
     */
    public static CompletableFuture<Void> currentReload() { return reload; }

    static LivePluginLink.StatusReport statusReportForTest() {
        return statusReport();
    }

    /**
     * Registers the client-side {@code /lattice_models live start [port]|stop|status} commands.
     *
     * @param event client command registration event
     */
    @SubscribeEvent
    public static void registerCommands(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("lattice_models")
                .requires(source -> LocalPreviewGate.isLocalSingleplayer())
                .then(Commands.literal("live")
                        .then(Commands.literal("start")
                                .executes(context -> runStart(context.getSource(), DEFAULT_PORT))
                                .then(Commands.argument(
                                                "port",
                                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(
                                                        LivePluginLink.MIN_PORT, LivePluginLink.MAX_PORT))
                                        .suggests((context, builder) ->
                                                net.minecraft.commands.SharedSuggestionProvider.suggest(
                                                        new String[]{String.valueOf(DEFAULT_PORT)}, builder))
                                        .executes(context -> runStart(
                                                context.getSource(),
                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(
                                                        context, "port")))))
                        .then(Commands.literal("stop").executes(context -> {
                            stop();
                            context.getSource().sendSuccess(() -> Component.literal("已停止自动同步"), false);
                            return 1;
                        }))
                        .then(Commands.literal("status").executes(context -> {
                            for (String line : statusLines()) {
                                context.getSource().sendSuccess(() -> Component.literal(line), false);
                            }
                            return 1;
                        }))));
    }

    private static int runStart(CommandSourceStack source, int port) {
        try {
            start(port);
            return 1;
        } catch (IOException | IllegalArgumentException failure) {
            source.sendFailure(Component.literal("无法开启同步：" + failure.getMessage()));
            return 0;
        }
    }

    private static List<String> statusLines() {
        if (!enabled()) {
            return List.of("自动同步未开启");
        }
        List<String> lines = new ArrayList<>();
        lines.add("正在监控 " + (directory == null ? "?" : directory.toAbsolutePath())
                + "（端口 " + currentPort + "）；已重载 " + completedReloads + " 次");
        LivePluginLink currentLink = link;
        if (currentLink == null) {
            lines.add("与 Blockbench 连接：未连接");
        } else {
            String plugin = currentLink.pluginId() == null ? "" : "（插件 " + currentLink.pluginId() + "）";
            String label = clientLabel.isBlank() ? "" : "；客户端标签：" + clientLabel;
            lines.add("与 Blockbench 连接：" + currentLink.state().displayName() + plugin + label);
            if (currentLink.state() == LivePluginLink.State.CONNECTED_INACTIVE) {
                lines.add("已连接 Blockbench，但当前不是活动客户端；请在 Blockbench 连接列表中切换为活动客户端");
            }
            if (currentLink.lastError() != null && !currentLink.lastError().equals(lastError)) {
                lines.add("连接错误：" + currentLink.lastError());
            }
        }
        if (lastError != null) {
            lines.add("最后错误：" + lastError);
        }
        try {
            lines.add(LivePreviewCommands.previewSummary());
        } catch (RuntimeException ignored) {
            // Status remains useful even if the preview scan is unavailable.
        }
        return lines;
    }

    /**
     * Client tick entry: flushes pending chat messages, enforces the multiplayer gate and
     * polls the local marker with the shared 350ms debounce and single-flight reload path.
     *
     * @param event client post-tick event
     */
    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        playerInWorld = mc.player != null && mc.level != null;
        flushPendingMessages(mc);
        if (state == null) return;
        if (!LocalPreviewGate.isLocalSingleplayer()) {
            stop();
            message(MULTIPLAYER_STOP_MESSAGE);
            return;
        }
        long now = System.nanoTime() / 1_000_000L;
        if (now < nextPoll || mc.getOverlay() != null) return;
        nextPoll = now + 100;
        try {
            if (!mc.getResourcePackRepository().getSelectedIds().contains("file/lattice_live")) {
                stop();
                message("预览资源包已关闭，自动同步停止；可用 /lattice_models live start 重新开启");
                return;
            }
            DirectoryVfs vfs = liveVfs;
            if (vfs == null && directory != null) {
                vfs = openLiveVfs(directory);
                try {
                    ensurePackDefaults(vfs);
                } catch (IOException | RuntimeException failure) {
                    vfs.close();
                    throw failure;
                }
                liveVfs = vfs;
            }
            if (vfs != null) {
                String signature = pollMarker(vfs, state, now);
                if (signature != null && !signature.equals(lastMarkerSignature)) {
                    lastMarkerSignature = signature;
                    LivePreviewIndex.refreshFromVfs(vfs);
                }
            }
            if (reload != null && !reload.isDone()) return;
            String publication = state.beginReload(now);
            if (publication == null) return;
            var owner = state;
            try { reload = mc.reloadResourcePacks(); }
            catch (RuntimeException failure) {
                owner.completeReload(publication);
                throw failure;
            }
            DirectoryVfs indexingVfs = vfs;
            reload.whenComplete((ignored, failure) -> mc.execute(() -> {
                if (state != owner) return;
                owner.completeReload(publication);
                if (failure != null) fail("自动重载失败，请修正模型后重新保存", failure);
                else {
                    completedReloads++;
                    lastError = null;
                    if (indexingVfs != null) {
                        LivePreviewIndex.refreshFromVfs(indexingVfs);
                    }
                    LOGGER.info("LATTICE_LIVE_MODEL_RELOAD_COMPLETE generation={}", completedReloads);
                    message("Blockbench 模型已自动重载");
                }
            }));
        } catch (Exception failure) {
            fail("自动同步读取失败：" + failure.getMessage(), failure);
        }
    }

    /**
     * Stops sync, drops pending messages from the world being left, and clears the preview index
     * when the client leaves a world. Active sync shows a neutral stop notice; multiplayer
     * refusals are reported on login or tick outside a private local singleplayer world.
     *
     * @param event client logout event
     */
    @SubscribeEvent
    public static void onLoggedOut(ClientPlayerNetworkEvent.LoggingOut event) {
        String notice = handleLogout(state != null);
        if (state != null) {
            stop();
        }
        deliverTransientMessage(notice);
        LivePreviewIndex.clear();
    }

    /**
     * Drops queued messages from the previous world and returns the logout notice, if any.
     *
     * @param syncWasEnabled whether automatic sync was active before logout
     * @return neutral stop notice when sync was active, otherwise {@code null}
     */
    static @Nullable String handleLogout(boolean syncWasEnabled) {
        clearPendingMessages();
        return syncWasEnabled ? LOGOUT_STOP_MESSAGE : null;
    }

    /**
     * Returns the refusal notice when a login lands outside a private local singleplayer world.
     *
     * @param syncWasEnabled whether automatic sync was active before login
     * @param localSingleplayer whether the new world passes {@link LocalPreviewGate}
     * @return multiplayer stop notice when sync must be stopped, otherwise {@code null}
     */
    static @Nullable String loginStopMessage(boolean syncWasEnabled, boolean localSingleplayer) {
        return syncWasEnabled && !localSingleplayer ? MULTIPLAYER_STOP_MESSAGE : null;
    }

    /**
     * Stops sync if a login lands outside a private local singleplayer world.
     *
     * @param event client login event
     */
    @SubscribeEvent
    public static void onLoggedIn(ClientPlayerNetworkEvent.LoggingIn event) {
        String notice = loginStopMessage(state != null, LocalPreviewGate.isLocalSingleplayer());
        if (notice != null) {
            stop();
            message(notice);
        }
    }

    private static void fail(String text, Throwable failure) {
        if (text.equals(lastError)) return;
        lastError = text;
        LOGGER.warn(text, failure);
        message(text);
    }

    /**
     * Displays a chat message on the main thread or queues it once for the next world entry.
     * Pending messages are deduplicated and capped at 16 entries.
     *
     * @param text message text to send
     */
    public static void message(String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.isSameThread()) {
            mc.player.displayClientMessage(Component.literal(text), false);
            return;
        }
        queuePendingMessage(text);
        if (!mc.isSameThread()) {
            mc.execute(LiveModelSync::flushPendingMessages);
        }
    }

    static void queuePendingMessage(String text) {
        synchronized (MESSAGE_LOCK) {
            PENDING_MESSAGES.add(text);
            while (PENDING_MESSAGES.size() > MAX_PENDING_MESSAGES) {
                Iterator<String> iterator = PENDING_MESSAGES.iterator();
                iterator.next();
                iterator.remove();
            }
        }
    }

    static void clearPendingMessages() {
        synchronized (MESSAGE_LOCK) {
            PENDING_MESSAGES.clear();
        }
    }

    static List<String> pendingMessagesSnapshot() {
        synchronized (MESSAGE_LOCK) {
            return List.copyOf(PENDING_MESSAGES);
        }
    }

    private static void deliverTransientMessage(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.player != null && mc.isSameThread()) {
            mc.player.displayClientMessage(Component.literal(text), false);
        }
    }

    private static void flushPendingMessages() {
        flushPendingMessages(Minecraft.getInstance());
    }

    private static void flushPendingMessages(Minecraft mc) {
        if (mc.player == null) {
            return;
        }
        List<String> drained;
        synchronized (MESSAGE_LOCK) {
            if (PENDING_MESSAGES.isEmpty()) {
                return;
            }
            drained = new ArrayList<>(PENDING_MESSAGES);
            PENDING_MESSAGES.clear();
        }
        for (String text : drained) {
            mc.player.displayClientMessage(Component.literal(text), false);
        }
    }
}

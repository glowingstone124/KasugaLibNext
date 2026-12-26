package cn.kycraft.lattice.uip.ldlib;

import com.google.gson.Gson;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.mojang.logging.LogUtils;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import java.util.*;

/** Development-only observer. Read live LDLib widgets, including list content order and native values. */
@EventBusSubscriber(modid = LdLibUiProvider.MOD_ID, value = Dist.CLIENT)
final class SharedFileProbe {
    private static final Gson JSON = new Gson();
    private static String last;
    private static int ticks;
    private static boolean held, dropped;
    private static java.lang.ref.WeakReference<SharedScreen> attached = new java.lang.ref.WeakReference<>(null);

    @SubscribeEvent
    static void opened(net.neoforged.neoforge.client.event.ScreenEvent.Init.Post event) {
        if (!Boolean.getBoolean("lattice.sharedTest") || !(event.getScreen() instanceof SharedScreen screen)
                || screen == attached.get()) return;
        attached = new java.lang.ref.WeakReference<>(screen);
        var menu = screen.mirror.menu;
        var receive = menu.receive;
        menu.receive = part -> {
            if (part.hasUUID("LatticeFrame")) {
                int offset = part.getInt("Offset");
                LogUtils.getLogger().info("SHARED part {} / {}", offset, part.getInt("Length"));
                if (offset > 0 && !dropped && Boolean.getBoolean("lattice.dropPart")) {
                    dropped = true;
                    LogUtils.getLogger().info("SHARED dropped {}", offset);
                    return;
                }
            }
            receive.accept(part);
        };
    }

    @SubscribeEvent
    static void observe(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("lattice.sharedTest")) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null) {
            ticks = 0;
            return;
        }
        if (++ticks == 60) mc.player.connection.sendCommand("sharedtest");
        if (!(mc.screen instanceof SharedScreen screen)) return;
        var mirror = screen.mirror;
        if (mirror.revision < 0) return;
        probeKeys(mc, screen, mirror);
        var state = new LinkedHashMap<String, Object>();
        state.put("rev", mirror.revision);
        state.put("request", mirror.lastRequest);
        state.put("ack", mirror.acknowledged);
        state.put("modal", mirror.modal);
        state.put("pointers", mirror.pointers.size());
        var nodes = new ArrayList<List<Object>>();
        var centers = new LinkedHashMap<String, List<Integer>>();
        for (var root : mirror.host.getChildren()) read(mirror, root, nodes, centers);
        state.put("nodes", nodes);
        state.put("centers", centers);
        String snapshot = JSON.toJson(state);
        if (!snapshot.equals(last)) {
            LogUtils.getLogger().info("SHARED state {}", snapshot);
            last = snapshot;
        }
    }

    // Opt-in fault injection travels over the actual menu connection, without a server-side test backdoor.
    private static void probeKeys(Minecraft mc, SharedScreen screen, SharedMirror mirror) {
        long window = mc.getWindow().getWindow();
        boolean replay = GLFW.glfwGetKey(window, GLFW.GLFW_KEY_F6) == GLFW.GLFW_PRESS;
        boolean gap = GLFW.glfwGetKey(window, GLFW.GLFW_KEY_F7) == GLFW.GLFW_PRESS;
        boolean text = GLFW.glfwGetKey(window, GLFW.GLFW_KEY_F8) == GLFW.GLFW_PRESS;
        if (!held && replay) {
            var menu = mirror.menu;
            int id = mirror.ids.entrySet().stream().filter(e -> e.getKey().getId().equals("next"))
                    .findFirst().orElseThrow().getValue();
            PacketDistributor.sendToServer(new SharedWire.Input(menu.containerId, menu.view, mirror.lastRequest,
                    id, SharedWire.Op.CLICK, "", 0));
            LogUtils.getLogger().info("SHARED replay {}", mirror.lastRequest);
        }
        if (!held && gap) {
            var receiver = mirror.menu.receive;
            mirror.menu.receive = tag -> {
                if (tag.hasUUID("LatticeFrame")) {
                    if (tag.getInt("Offset") + tag.getByteArray("Bytes").length == tag.getInt("Length")) {
                        mirror.menu.receive = receiver;
                        LogUtils.getLogger().info("SHARED skipped patch {}", tag.getUUID("LatticeFrame"));
                    }
                } else if (tag.contains("base") && !tag.getBoolean("full")) {
                    mirror.menu.receive = receiver;
                    LogUtils.getLogger().info("SHARED skipped patch {}", tag.getLong("revision"));
                } else receiver.accept(tag);
            };
        }
        if (!held && text) {
            for (char c : "测试".toCharArray()) screen.charTyped(c, 0);
        }
        held = replay || gap || text;
    }

    private static void read(SharedMirror mirror, UIElement widget, List<List<Object>> nodes,
                             Map<String, List<Integer>> centers) {
        if (!mirror.ids.containsKey(widget)) return; // LDLib mounts local popups on the host.
        Object value = switch (widget) {
            case Label label -> label.getText().getString();
            case Button button -> button.text.getText().getString();
            case Switch toggle -> toggle.getValue();
            case TextField field -> field.getValue();
            case Selector<?> selector -> String.valueOf(selector.getValue());
            default -> "";
        };
        if (value instanceof String text && text.length() > 1000) value = text.hashCode();
        nodes.add(List.of(mirror.ids.get(widget), widget.getId(), SharedTree.kind(widget), value));
        if (!widget.getId().isEmpty()) {
            centers.put(widget.getId(), List.of(Math.round(widget.getPositionX() + widget.getSizeWidth() / 2),
                    Math.round(widget.getPositionY() + widget.getSizeHeight() / 2)));
        }
        for (var child : SharedTree.children(widget)) read(mirror, child, nodes, centers);
    }
}

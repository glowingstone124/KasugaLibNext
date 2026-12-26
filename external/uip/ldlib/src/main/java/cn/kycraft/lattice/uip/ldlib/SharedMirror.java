package cn.kycraft.lattice.uip.ldlib;

import cn.kycraft.lattice.core.ui.SharedFrames;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.*;

import static cn.kycraft.lattice.uip.ldlib.SharedWire.Op;

/** One local DOM. Only application node ids are shared with the server. */
final class SharedMirror {
    private final SharedFrames.Receiver frames = new SharedFrames.Receiver();
    final SharedMenu menu;
    final UIElement host;
    final Map<Integer, UIElement> widgets = new LinkedHashMap<>();
    final Map<UIElement, Integer> ids = new IdentityHashMap<>();
    final Map<Integer, CompoundTag> states = new LinkedHashMap<>();
    final Set<Integer> editors = new HashSet<>();
    final Map<UUID, CompoundTag> pointers = new HashMap<>();
    private final Map<Integer, Long> pending = new HashMap<>();
    private final Map<Integer, Integer> edits = new HashMap<>();
    long revision = -1;
    long lastRequest;
    long acknowledged;
    int modal;
    private int failures;
    private boolean ready;
    private boolean applying;
    private int lastPointer = -1;
    private int lastPosition;
    private long nextPointerTime;

    SharedMirror(SharedMenu menu) {
        this.menu = menu;
        host = menu.modularUI.ui.rootElement;
        menu.receive = this::receivePart;
        resync();
    }

    private void resync() {
        frames.reset();
        ready = false;
        host.setActive(false);
        send(0, 0, Op.SNAPSHOT, "", 0);
    }

    private void send(long seq, int node, Op op, String value, int position) {
        PacketDistributor.sendToServer(new SharedWire.Input(menu.containerId, menu.view, seq, node, op, value, position));
    }

    private long submit(int id, Op op, String value, int token) {
        if (!ready || applying || !widgets.containsKey(id)) return 0;
        long seq = lastRequest = cn.kycraft.lattice.core.ui.SharedAttachment.requestKey();
        if (op == Op.EDIT || op == Op.TOGGLE || op == Op.SELECT) pending.put(id, seq);
        send(seq, id, op, value, token);
        return seq;
    }

    private UIElement create(int id, String kind) {
        return switch (kind) {
            case "panel" -> new UIElement();
            case "list" -> new ScrollerView();
            case "label" -> new Label();
            case "button" -> new Button().setOnClick(event -> submit(id, Op.CLICK, "", 0));
            case "switch" -> new Switch().setOnSwitchChanged(value -> submit(id, Op.TOGGLE, "", 0));
            case "select" -> new Selector<String>().setOnValueChanged(key -> submit(id, Op.SELECT, key, 0));
            case "text" -> field(id);
            default -> throw new IllegalStateException("Unknown widget " + kind);
        };
    }

    private TextField field(int id) {
        var field = new TextField().setTextValidator(value -> value.length() <= SharedWire.MAX_TEXT);
        field.addEventListener(UIEvents.FOCUS, event -> {
            if (!applying && ready && field.isActiveInHierarchy()) {
                edits.put(id, (int) submit(id, Op.FOCUS, "", 0));
            }
        });
        field.addEventListener(UIEvents.BLUR, event -> {
            var token = edits.remove(id);
            if (token != null) submit(id, Op.BLUR, "", token);
        });
        field.setTextResponder(value -> {
            var token = edits.get(id);
            if (token != null) submit(id, Op.EDIT, value, token);
        });
        return field;
    }

    void renew() {
        edits.forEach((id, token) -> submit(id, Op.FOCUS, "", token));
    }

    void tickFrames() {
        if (frames.expire()) recover();
    }

    private void receivePart(CompoundTag part) {
        try {
            var frame = frames.accept(part);
            if (frame != null) receive(frame);
        } catch (java.io.IOException invalid) {
            recover();
        }
    }

    private void recover() {
        if (++failures <= 2) resync();
        else {
            menu.inventory.player.sendSystemMessage(Component.literal("Shared screen transfer failed"));
            menu.inventory.player.closeContainer();
        }
    }

    private void receive(CompoundTag body) {
        if (body.hasUUID("pointer")) {
            var viewer = body.getUUID("pointer");
            if (body.getInt("node") == 0) pointers.remove(viewer);
            else pointers.put(viewer, body);
            return;
        }
        boolean full = body.getBoolean("full");
        if (!full && !ready) return;
        applying = true;
        try {
            if (body.contains("ack")) {
                acknowledge(body);
                return;
            }
            long next = body.getLong("revision");
            if (!full && next <= revision) return;
            if (!full && revision != body.getLong("base")) {
                resync();
                return;
            }
            if (full) {
                menu.modularUI.clearFocus();
                editors.clear();
                widgets.clear();
                ids.clear();
                states.clear();
                pending.clear();
                edits.clear();
                pointers.clear();
                host.clearAllChildren();
                acknowledged = lastRequest = 0;
            }
            apply(body, full);
            revision = next;
            ready = true;
            host.setActive(true);
            failures = 0;
        } catch (RuntimeException e) {
            LogUtils.getLogger().error("Shared screen update failed at revision {}", revision, e);
            if (++failures < 2) resync();
            else {
                menu.inventory.player.sendSystemMessage(Component.literal("Incompatible shared UI"));
                menu.inventory.player.closeContainer();
            }
        } finally {
            applying = false;
        }
    }

    private void acknowledge(CompoundTag body) {
        long ack = body.getLong("ack");
        if (ack == acknowledged) return;
        if (body.getLong("revision") > revision) {
            resync();
            return;
        }
        acknowledged = ack;
        int id = body.getInt("node");
        String status = body.getString("status");
        if (!status.equals("ok")) {
            menu.inventory.player.displayClientMessage(Component.literal("Shared UI: " + status), true);
            if (widgets.get(id) instanceof TextField field && Objects.equals(edits.get(id), body.getInt("editToken"))) {
                edits.remove(id);
                field.blur();
            }
        }
        if (pending.remove(id, ack) && widgets.containsKey(id)) {
            value(widgets.get(id), states.get(id));
        }
    }

    private void apply(CompoundTag body, boolean full) {
        for (int id : body.getIntArray("removed")) {
            var old = Objects.requireNonNull(widgets.remove(id));
            if (old instanceof Selector<?> selector) selector.hide();
            old.blur();
            editors.remove(id);
            ids.remove(old);
            states.remove(id);
            edits.remove(id);
            pending.remove(id);
            old.removeSelf();
        }
        var changed = body.getList("nodes", Tag.TAG_COMPOUND);
        var ordered = new ArrayList<Integer>();
        for (int i = 0; i < changed.size(); i++) {
            var tag = changed.getCompound(i);
            int id = tag.getInt("id");
            var old = states.put(id, tag);
            UIElement node = widgets.computeIfAbsent(id, k -> create(k, tag.getString("kind")));
            ids.put(node, id);
            if (old == null || !Objects.equals(old.get("children"), tag.get("children"))) ordered.add(id);
            if (old == null || !Objects.equals(old.get("classes"), tag.get("classes"))) {
                node.setClasses(strings(tag, "classes").toArray(String[]::new));
            }
            if (!node.getId().equals(tag.getString("name"))) node.setId(tag.getString("name"));
            node.setVisible(tag.getBoolean("visible"));
            if (node.isDisplayed() != tag.getBoolean("display")) node.setDisplay(tag.getBoolean("display"));
            if (!pending.containsKey(id)) value(node, tag);
        }
        if (full) host.addChild(widgets.values().iterator().next());
        for (int id : ordered) {
            UIElement node = widgets.get(id);
            var children = Arrays.stream(states.get(id).getIntArray("children"))
                    .mapToObj(key -> Objects.requireNonNull(widgets.get(key))).toList();
            for (var child : children) {
                if (child.getParent() == null) {
                    if (node instanceof ScrollerView scroll) scroll.addScrollViewChild(child);
                    else node.addChild(child);
                }
            }
            if (!children.isEmpty()) {
                (node instanceof ScrollerView scroll ? scroll.viewContainer : node).reorderChildren(children);
            }
        }
        int nextModal = body.getInt("modal");
        if (full || modal != nextModal || !ordered.isEmpty()) {
            modal = nextModal;
            widgets.keySet().forEach(this::activation);
        } else {
            for (Tag node : changed) activation(((CompoundTag) node).getInt("id"));
        }
    }

    private void activation(int id) {
        var tag = states.get(id);
        var node = widgets.get(id);
        boolean active = tag.getBoolean("active") && (!(node instanceof Button) || tag.getBoolean("click"));
        if (modal != 0 && !(node.getClass() == UIElement.class || node instanceof ScrollerView)) {
            boolean inside = false;
            for (var p = node; p != null; p = p.getParent()) if (p == widgets.get(modal)) inside = true;
            active &= inside;
        }
        if (tag.hasUUID("editor") && !tag.getUUID("editor").equals(menu.inventory.player.getUUID())) {
            editors.add(id);
            active = false;
        } else editors.remove(id);
        if (!active) {
            edits.remove(id);
            if (node instanceof Selector<?> selector) selector.hide();
            node.blur();
        }
        if (active != node.isActive()) node.setActive(active);
    }

    private List<String> strings(CompoundTag tag, String name) {
        return tag.getList(name, Tag.TAG_STRING).stream().map(Tag::getAsString).toList();
    }

    @SuppressWarnings("unchecked")
    private void value(UIElement node, CompoundTag tag) {
        var value = tag.getString("value");
        if (node instanceof Button button) {
            button.setText(Component.Serializer.fromJson(value, menu.inventory.player.registryAccess()));
        } else if (node instanceof Label label) {
            label.setText(Component.Serializer.fromJson(value, menu.inventory.player.registryAccess()));
        } else if (node instanceof Switch toggle) {
            toggle.setOn(tag.getBoolean("value"), false);
        } else if (node instanceof Selector<?> raw) {
            var selector = (Selector<String>) raw;
            var options = strings(tag, "options");
            if (!options.equals(selector.getCandidates())) selector.setCandidates(options);
            String selected = tag.contains("value") ? value : null;
            if (!Objects.equals(selector.getValue(), selected)) selector.setSelected(selected, false);
        } else if (node instanceof TextField field && !value.equals(field.getValue())) {
            int cursor = field.getCursorPos();
            field.setValue(value, false);
            if (field.isFocused()) field.setCursor(Math.min(cursor, value.length()));
        }
    }

    boolean visibleAt(UIElement node, int x, int y) {
        for (var hit = menu.modularUI.hitTestAtScreen(x, y); hit != null; hit = hit.getParent()) {
            if (hit == node) return true;
        }
        return false;
    }

    void point(int x, int y, long now) {
        if (!ready || now < nextPointerTime) return;
        nextPointerTime = now + 100;
        var node = menu.modularUI.hitTestAtScreen(x, y);
        while (node != null && !ids.containsKey(node)) node = node.getParent();
        int id = node == null ? 0 : ids.get(node);
        int pos = node == null ? 0 : (fraction(x, node.getPositionX(), node.getSizeWidth()) << 16)
                | fraction(y, node.getPositionY(), node.getSizeHeight());
        if (id == lastPointer && pos == lastPosition) return;
        lastPointer = id;
        lastPosition = pos;
        send(0, id, Op.POINTER, "", pos);
    }

    private int fraction(float x, float start, float length) {
        return Math.clamp(Math.round(65535f * (x - start) / Math.max(1, length)), 0, 65535);
    }
}

package cn.kycraft.lattice.uip.ldlib;

import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.ToIntFunction;

/** Wire state contains application children only. LDLib builds the decorations inside each widget. */
final class SharedTree {
    static List<UIElement> children(UIElement node) {
        var host = node instanceof ScrollerView scroll ? scroll.viewContainer : node;
        return host.getChildren().stream().filter(child -> !child.isInternalUI()).toList();
    }

    static void reorder(UIElement node, List<UIElement> order) {
        var host = node instanceof ScrollerView scroll ? scroll.viewContainer : node;
        var all = new java.util.ArrayList<>(host.getChildren());
        var next = order.iterator();
        for (int index = 0; index < all.size(); index++) {
            if (all.get(index).isInternalUI()) continue;
            if (!next.hasNext()) throw new IllegalArgumentException("Missing application child");
            all.set(index, next.next());
        }
        if (next.hasNext()) throw new IllegalArgumentException("Unexpected application child");
        host.reorderChildren(all);
    }

    static String kind(UIElement node) {
        var type = node.getClass();
        if (type == UIElement.class) return "panel";
        if (type == Button.class) return "button";
        if (type == ScrollerView.class) return "list";
        if (type == Label.class) return "label";
        if (type == Switch.class) return "switch";
        if (type == Selector.class) return "select";
        if (type == TextField.class) return "text";
        throw new IllegalArgumentException("Unsupported shared widget " + type.getName());
    }

    static CompoundTag encode(UIElement node, ToIntFunction<UIElement> id, HolderLookup.Provider registries) {
        var tag = new CompoundTag();
        tag.putInt("id", id.applyAsInt(node));
        tag.putString("kind", kind(node));
        tag.putString("name", node.getId());
        var classes = new ListTag();
        node.getClasses().forEach(name -> classes.add(StringTag.valueOf(name)));
        tag.put("classes", classes);
        tag.putBoolean("visible", node.isVisible());
        tag.putBoolean("active", node.isActive());
        tag.putBoolean("display", node.isDisplayed());
        tag.putIntArray("children", children(node).stream().mapToInt(id).toArray());
        if (node instanceof Button button) {
            tag.putString("value", Component.Serializer.toJson(button.text.getText(), registries));
        } else if (node instanceof Label label) {
            tag.putString("value", Component.Serializer.toJson(label.getText(), registries));
        } else if (node instanceof Switch toggle) {
            tag.putBoolean("value", toggle.getValue());
        } else if (node instanceof Selector<?> selector) {
            var candidates = new ListTag();
            for (Object option : selector.getCandidates()) {
                if (!(option instanceof String key) || key.length() > SharedWire.MAX_TEXT) {
                    throw new IllegalArgumentException("Shared selectors require short string keys");
                }
                candidates.add(StringTag.valueOf(key));
            }
            tag.put("options", candidates);
            if (selector.getValue() != null) tag.putString("value", (String) selector.getValue());
        } else if (node instanceof TextField field) {
            String text = field.getValue();
            if (text.length() > SharedWire.MAX_TEXT)
                throw new IllegalArgumentException("Shared TextField '" + field.getId()
                        + "' exceeds " + SharedWire.MAX_TEXT + " UTF-16 code units");
            tag.putString("value", text);
        }
        return tag;
    }

    private Map<Integer, CompoundTag> current = Map.of();
    private int modal;
    private long revision;

    boolean contains(int id) {
        return current.containsKey(id);
    }

    long revision() {
        return revision;
    }

    CompoundTag snapshot() {
        var tag = frame(-1, current, new int[0]);
        tag.putBoolean("full", true);
        return tag;
    }

    CompoundTag publish(Map<Integer, CompoundTag> next, int nextModal) {
        var changed = new LinkedHashMap<Integer, CompoundTag>();
        next.forEach((id, node) -> {
            if (!node.equals(current.get(id))) changed.put(id, node);
        });
        int[] removed = current.keySet().stream().filter(id -> !next.containsKey(id)).mapToInt(i -> i).toArray();
        if (changed.isEmpty() && removed.length == 0 && modal == nextModal) return null;
        current = next;
        modal = nextModal;
        long base = revision++;
        return frame(base, changed, removed);
    }

    private CompoundTag frame(long base, Map<Integer, CompoundTag> values, int[] removed) {
        var body = new CompoundTag();
        body.putLong("base", base);
        body.putLong("revision", revision);
        body.putInt("modal", modal);
        var nodes = new ListTag();
        nodes.addAll(values.values());
        body.put("nodes", nodes);
        body.putIntArray("removed", removed);
        return body;
    }
}

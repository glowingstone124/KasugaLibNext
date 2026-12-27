package cn.kycraft.lattice.uip.ldlib;

import cn.kycraft.lattice.core.ui.SharedAttachment;
import cn.kycraft.lattice.core.ui.SharedFrames;
import com.lowdragmc.lowdraglib2.gui.ui.ModularUI;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.lowdragmc.lowdraglib2.gui.ui.style.StylesheetManager;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * One application-owned LDLib tree. Construct, mutate and close it on the logical server thread.
 * Each attachment receives its own menu. All viewers share the same state revision. The device owns ticking and lifetime.
 * Limit server-set TextField values to 2048 UTF-16 code units, matching the edit codec.
 * Use style classes for layout and {@link #update} for mutations outside an input callback.
 */
public final class SharedModularUI extends ModularUI implements AutoCloseable {
    private record Action(TextField dependency, Consumer<ServerPlayer> run) {}
    private record Lease(SharedMenu view, int token, long expires) {}

    private final Map<UIElement, Integer> ids = new IdentityHashMap<>();
    private final Map<Integer, UIElement> live = new HashMap<>();
    private final Map<Button, Action> actions = new IdentityHashMap<>();
    private final Map<TextField, Predicate<String>> validators = new IdentityHashMap<>();
    private final Map<TextField, Lease> leases = new IdentityHashMap<>();
    private final Deque<UIElement> modals = new ArrayDeque<>();
    private final Set<SharedMenu> viewers = new LinkedHashSet<>();
    private final SharedTree tree = new SharedTree();
    private final Predicate<ServerPlayer> access;
    private final Predicate<ServerPlayer> control;
    private final ResourceLocation sheet;
    private int nextId;
    private boolean dirty = true;
    private boolean closed;

    private SharedModularUI(UI ui, ResourceLocation sheet, Predicate<ServerPlayer> access, Predicate<ServerPlayer> control) {
        super(ui, null);
        this.access = access;
        this.control = control;
        this.sheet = sheet;
        setMenu(null);
    }

    /** Mount a fresh tree with the default theme for a public application. Everyone attached can operate it. */
    public static SharedModularUI create(UI ui) {
        return create(ui, StylesheetManager.MODERN, player -> true, player -> true);
    }

    /**
     * Mount a fresh tree. The client loads the supplied LDLib stylesheet in addition to the modern theme.
     * The server rechecks access for viewing and control for input. Predicates should read current device state.
     * @throws IllegalArgumentException if another UI owns the root
     */
    public static SharedModularUI create(UI ui, ResourceLocation sheet, Predicate<ServerPlayer> access,
                                         Predicate<ServerPlayer> control) {
        if (ui.rootElement.getModularUI() != null) throw new IllegalArgumentException("Root already mounted");
        return new SharedModularUI(ui, sheet, access, control);
    }

    /** Open an independent view with the given menu title. Returns false when unavailable or denied. */
    public boolean attach(ServerPlayer player, Component title) {
        if (!valid(player) || !NetworkRegistry.hasChannel(player.connection, SharedWire.Frame.TYPE.id())) return false;
        var attachment = new SharedAttachment();
        UUID view = attachment.id();
        return player.openMenu(new SimpleMenuProvider((id, inventory, actor) ->
                new SharedMenu(id, inventory, view, sheet, this, attachment), title), buf -> {
            buf.writeUUID(view);
            buf.writeResourceLocation(sheet);
        }).isPresent();
    }

    /** Bind the current button mount to a left press by an authorized player. Unmounting revokes the binding. */
    public void onClick(Button button, Consumer<ServerPlayer> action) {
        onClick(button, null, action);
    }

    /** Bind an action that consumes a shared draft. Saves wait for an accepted draft and a free or owned field. */
    public void onClick(Button button, TextField draft, Consumer<ServerPlayer> action) {
        actions.put(button, new Action(draft, Objects.requireNonNull(action)));
        dirty = true;
    }

    /**
     * Validate committed plain text on the server before notifying the field's listeners.
     * The predicate lives for this mount. Saving a rejected draft requires a subsequent accepted edit.
     */
    public void validate(TextField field, Predicate<String> accepts) {
        validators.put(field, Objects.requireNonNull(accepts));
    }

    /** Restrict input to a mounted subtree. Removing it restores the preceding modal, if any. */
    public void modal(UIElement node) {
        if (!ids.containsKey(node) || node.isInternalUI()) throw new IllegalArgumentException("Expected a mounted panel");
        modals.remove(node);
        modals.push(node);
        leases.keySet().removeIf(field -> !allowed(field));
        dirty = true;
    }

    /** Send a private message to the player operating this view. The shared tree stays unchanged. */
    public void reply(ServerPlayer player, Component message) {
        if (player.containerMenu instanceof SharedMenu menu && menu.owner == this) player.sendSystemMessage(message);
    }

    /** Run a device update and publish changed values at the next flush, including changes made before an exception. */
    public void update(Runnable change) {
        if (closed) throw new IllegalStateException("Application closed");
        try { change.run(); } finally { dirty = true; }
    }

    /** Schedule a value check after changing a mounted element directly on the server thread. */
    public void changed(UIElement node) {
        if (ids.containsKey(node)) dirty = true;
    }

    /** Supply a permutation of the application children. Internal LDLib widgets retain their slots. */
    public void reorder(UIElement panel, List<UIElement> order) {
        update(() -> SharedTree.reorder(panel, order));
    }

    /** Each LDLib mount gets a fresh identity, even when the same object is reinserted. */
    @Override public void registerElement(UIElement node) {
        super.registerElement(node);
        if (node != null && !ids.containsKey(node)) {
            ids.put(node, ++nextId);
            live.put(nextId, node);
            dirty = true;
        }
    }

    /** Revoke inputs synchronously, before a subsequent command can reference this mount. */
    @Override public void unregisterElement(UIElement node) {
        super.unregisterElement(node);
        Integer id = ids.remove(node);
        if (id == null) return;
        live.remove(id);
        actions.remove(node);
        leases.remove(node);
        validators.remove(node);
        if (node instanceof TextField) viewers.forEach(view -> view.rejectedEdits.remove(id));
        modals.remove(node);
        dirty = true;
    }

    boolean valid(ServerPlayer player) {
        return !closed && access.test(player);
    }

    private boolean allowed(UIElement node) {
        boolean inside = modals.isEmpty();
        for (var p = node; p != null; p = p.getParent()) {
            if (!p.isActive() || !p.isVisible() || !p.isDisplayed()) return false;
            if (p == modals.peek()) inside = true;
        }
        return inside;
    }

    private void collect(UIElement node, ServerPlayer player, Map<Integer, CompoundTag> next) {
        var tag = SharedTree.encode(node, ids::get, player.registryAccess());
        if (actions.containsKey(node)) tag.putBoolean("click", true);
        var lease = leases.get(node);
        if (lease != null) {
            tag.putUUID("editor", lease.view.actor().getUUID());
            tag.putString("editorName", lease.view.actor().getGameProfile().getName());
        }
        next.put(ids.get(node), tag);
        for (var child : SharedTree.children(node)) collect(child, player, next);
    }

    void flush(ServerPlayer player) {
        long tick = player.server.getTickCount();
        if (leases.entrySet().removeIf(e -> e.getValue().expires <= tick || !allowed(e.getKey())
                || !control.test(e.getValue().view.actor()))) dirty = true;
        if (dirty) {
            var next = new LinkedHashMap<Integer, CompoundTag>();
            try {
                collect(ui.rootElement, player, next);
            } catch (IllegalArgumentException error) {
                com.mojang.logging.LogUtils.getLogger().error("Cannot publish shared UI", error);
                player.sendSystemMessage(Component.literal(error.getMessage()));
                close();
                return;
            }
            var patch = tree.publish(next, modals.isEmpty() ? 0 : ids.get(modals.peek()));
            dirty = false;
            if (patch != null && !viewers.isEmpty()) {
                var frame = SharedFrames.encode(patch);
                viewers.forEach(view -> frame.send(view::send));
            }
        }
        for (var view : viewers) {
            for (var result : view.results) {
                result.putLong("revision", tree.revision());
                view.send(result);
            }
            view.results.clear();
        }
    }

    void snapshot(SharedMenu view) {
        // A newcomer is not yet a patch recipient. Even a failure while flushing the
        // previous viewers must terminate its pending attachment.
        boolean delivered = false;
        try {
            // Applying a full tree clears this mirror's focus without sending BLUR.
            // Publish the release to existing viewers before preparing the replacement tree.
            leases.entrySet().removeIf(entry -> entry.getValue().view == view);
            dirty = true;
            flush(view.actor());
            if (closed) return;
            var frame = SharedFrames.encode(tree.snapshot());
            viewers.add(view);
            frame.send(view::send);
            for (var other : viewers) if (other != view && other.pointer != 0) view.send(pointer(other));
            view.ready = true;
            delivered = true;
        } finally {
            if (!delivered && view.actor().containerMenu == view) view.actor().closeContainer();
        }
    }

    void accept(SharedMenu view, SharedWire.Input input) {
        var player = view.actor();
        if (input.op() == SharedWire.Op.SNAPSHOT) {
            view.needsSnapshot = true;
            return;
        }
        if (!view.ready || !viewers.contains(view)) return;
        var node = live.get(input.node());
        long tick = player.server.getTickCount();
        if (input.op() == SharedWire.Op.POINTER) {
            if (tick == view.lastPointer || input.node() != 0 && (node == null || !tree.contains(input.node()))) return;
            view.lastPointer = tick;
            view.pointer = input.node();
            view.position = input.position();
            broadcastPointer(view);
            return;
        }
        if (!view.attachment.consume(input.view(), input.request())) return;
        String status;
        try {
            if (!control.test(player)) status = "denied";
            else if (node == null || !tree.contains(input.node())) status = "expired";
            else if (!allowed(node)) status = "blocked";
            else status = dispatch(view, input, node, tick);
        } catch (RuntimeException failure) {
            com.mojang.logging.LogUtils.getLogger().error("Shared UI callback failed for {} on node {}",
                    input.op(), input.node(), failure);
            if (node instanceof TextField field) {
                var lease = leases.get(field);
                if (lease != null && lease.view == view && lease.token == input.position())
                    leases.remove(field);
            }
            dirty = true;
            status = "error";
        }
        if (input.op() == SharedWire.Op.EDIT && node instanceof TextField && ids.containsKey(node)) {
            if (status.equals("ok")) view.rejectedEdits.remove(input.node());
            else view.rejectedEdits.add(input.node());
        }
        var result = new CompoundTag();
        result.putLong("ack", input.request());
        result.putInt("node", input.node());
        result.putInt("editToken", input.op() == SharedWire.Op.FOCUS && input.position() == 0
                ? (int) input.request() : input.position());
        result.putString("status", status);
        view.results.add(result);
    }

    private String dispatch(SharedMenu view, SharedWire.Input input, UIElement node, long tick) {
        switch (input.op()) {
            case CLICK -> {
                var action = actions.get(node);
                if (action == null) return "unsupported";
                if (action.dependency != null) {
                    var dependencyId = ids.get(action.dependency);
                    if (dependencyId == null || view.rejectedEdits.contains(dependencyId)) return "draft";
                    var lease = leases.get(action.dependency);
                    if (lease != null && lease.view != view) return "busy";
                }
                update(() -> action.run.accept(view.actor()));
            }
            case TOGGLE -> {
                if (!(node instanceof Switch toggle)) return "unsupported";
                update(() -> toggle.setOn(!toggle.getValue(), true));
            }
            case SELECT -> {
                if (!(node instanceof Selector<?> selector) || !selector.getCandidates().contains(input.value())) {
                    return "invalid";
                }
                update(() -> select(selector, input.value()));
            }
            case FOCUS, EDIT, BLUR -> {
                if (!(node instanceof TextField field)) return "unsupported";
                var lease = leases.get(field);
                if (lease != null && lease.expires <= tick) {
                    leases.remove(field);
                    lease = null;
                    dirty = true;
                }
                if (input.op() == SharedWire.Op.FOCUS && input.position() == 0) {
                    if (lease != null && lease.view != view) return "busy";
                    leases.entrySet().removeIf(e -> e.getValue().view == view);
                    leases.put(field, new Lease(view, (int) input.request(), tick + 160));
                    dirty = true;
                } else {
                    if (lease == null || lease.view != view || lease.token != input.position()) return "expired";
                    if (input.op() == SharedWire.Op.BLUR) {
                        leases.remove(field);
                        dirty = true;
                    } else {
                        leases.put(field, new Lease(view, lease.token, tick + 160));
                        if (input.op() == SharedWire.Op.EDIT) {
                            var validator = validators.get(field);
                            if (input.value().length() > SharedWire.MAX_TEXT || validator != null && !validator.test(input.value())) {
                                // The client drops focus on rejection. Release before processing another viewer.
                                leases.remove(field);
                                dirty = true;
                                return "invalid";
                            }
                            update(() -> field.setValue(input.value(), true));
                        }
                    }
                }
            }
            default -> { return "unsupported"; }
        }
        return "ok";
    }

    @SuppressWarnings("unchecked")
    private static void select(Selector<?> selector, String value) {
        ((Selector<String>) selector).setSelected(value, true);
    }

    private CompoundTag pointer(SharedMenu view) {
        var message = new CompoundTag();
        message.putUUID("pointer", view.view);
        message.putString("name", view.actor().getGameProfile().getName());
        message.putInt("node", view.pointer);
        message.putInt("pos", view.position);
        return message;
    }

    private void broadcastPointer(SharedMenu view) {
        var message = pointer(view);
        viewers.forEach(other -> { if (other != view) other.send(message); });
    }

    void detach(SharedMenu view) {
        if (!viewers.remove(view)) return;
        view.ready = false;
        view.pointer = 0;
        broadcastPointer(view);
        if (leases.values().removeIf(lease -> lease.view == view)) dirty = true;
    }

    /** End this application, close all its menus and release callbacks. Closing one viewer leaves the application alive. */
    @Override public void close() {
        if (closed) return;
        closed = true;
        for (var viewer : List.copyOf(viewers)) {
            if (viewer.actor().containerMenu == viewer) viewer.actor().closeContainer();
        }
        onRemoved();
        viewers.clear();
        actions.clear();
        validators.clear();
        leases.clear();
        ids.clear();
        live.clear();
        modals.clear();
    }
}

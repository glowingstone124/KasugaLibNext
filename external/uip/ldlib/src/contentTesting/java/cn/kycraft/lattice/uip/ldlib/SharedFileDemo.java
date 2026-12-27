package cn.kycraft.lattice.uip.ldlib;

import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.*;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.function.Consumer;

/** Opt-in development fixture. Each server owns one screen and one fresh, private test directory. */
@EventBusSubscriber(modid = LdLibUiProvider.MOD_ID)
final class SharedFileDemo {
    private static SharedFileDemo app;
    private final UIElement root = new UIElement().addClass("files");
    private final SharedModularUI ui = SharedModularUI.create(UI.of(root),
            ResourceLocation.fromNamespaceAndPath(LdLibUiProvider.MOD_ID, "lss/shared.lss"),
            ServerPlayer::isAlive, player -> !player.isSpectator());
    private final ScrollerView list = new ScrollerView();
    private final Label selection = new Label();
    private final Label result = new Label();
    private final TextField draft = new TextField();
    private final Switch toggle = new Switch();
    private final Selector<String> selector = new Selector<>();
    private final Path volume;
    private Path directory;
    private Path selected;
    private UIElement prompt;
    private int count = 5;
    private int deletes;
    private int toggles;

    @SubscribeEvent
    static void register(RegisterCommandsEvent event) {
        if (!Boolean.getBoolean("lattice.sharedTest")) return;
        event.getDispatcher().register(Commands.literal("sharedtest").executes(context -> {
            var player = context.getSource().getPlayerOrException();
            try {
                if (app == null) app = new SharedFileDemo();
                return app.ui.attach(player, Component.literal("Shared files")) ? 1 : 0;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }));
    }

    @SubscribeEvent
    static void stop(ServerStoppingEvent event) {
        if (app != null) app.ui.close();
        app = null;
    }

    private SharedFileDemo() throws IOException {
        volume = Files.createTempDirectory(Path.of("."), "shared-demo-");
        for (String path : List.of("a", "b")) {
            var folder = Files.createDirectory(volume.resolve(path));
            for (int i = 0; i < 12; i++) Files.writeString(folder.resolve("file-%02d.txt".formatted(i)), path + i);
        }
        LogUtils.getLogger().info("SHARED volume {}", volume);
        list.setId("list").addClass("file-list");
        selection.setId("selection");
        result.setId("result");
        draft.setId("draft").addClass("draft");
        ui.validate(draft, text -> text.length() <= 64);
        toggle.setId("toggle");
        toggle.setOnSwitchChanged(value -> report("Toggle " + ++toggles + " = " + value));
        selector.setCandidates(List.of("Red", "Green", "Blue")).setSelected("Red", false);
        selector.setId("choice").addClass("choice");
        selector.setOnValueChanged(value -> report("Choice " + value));
        var save = new Button().setText("Save", false);
        save.setId("save").addClass("action");
        ui.onClick(save, draft, actor -> report("Saved " + draft.getValue()));
        root.addChildren(new Label().setText("LATTICE   /   Shared files", false).addClass("heading"),
                row(button("dirA", "Disk A", p -> open("a")), button("dirB", "Disk B", p -> open("b")),
                        button("sort", "Reverse", p -> ui.reorder(list, list.viewContainer.getChildren().reversed().stream().toList())),
                        button("next", "Next", p -> report("Row " + ++count))),
                list, selection, row(draft, save, button("delete", "Delete", this::confirm)),
                row(selector, toggle, button("reset", "Reset", p -> {
                    toggle.setOn(false, false);
                    selector.setSelected("Red", false);
                    report("Reset");
                })), result);
        if (Boolean.getBoolean("lattice.sharedLarge")) {
            var extra = new UIElement().setVisible(false).setDisplay(false);
            var random = new Random(247);
            var data = new byte[6144];
            for (int i = 0; i < 20; i++) {
                random.nextBytes(data);
                extra.addChild(new Label().setText(Base64.getEncoder().encodeToString(data), false));
            }
            root.addChild(extra);
        }
        open("a");
        report("Row 5");
    }

    private UIElement row(UIElement... children) {
        return new UIElement().addClass("toolbar").addChildren(children);
    }

    private Button button(String id, String title, Consumer<ServerPlayer> action) {
        var b = new Button().setText(title, false);
        b.setId(id).addClass("action");
        ui.onClick(b, action);
        return b;
    }

    private void report(String message) {
        result.setText(message, false);
        LogUtils.getLogger().info("SHARED result {}", message);
    }

    private void open(String folder) {
        dismiss();
        selected = null;
        directory = volume.resolve(folder);
        selection.setText("Disk " + folder + "   /   No selection", false);
        list.clearAllScrollViewChildren();
        try (var stream = Files.list(directory)) {
            for (var path : stream.sorted().toList()) {
                String name = path.getFileName().toString();
                var b = new Button().setText(name, false);
                b.setId(name).addClass("file");
                ui.onClick(b, actor -> {
                    selected = path;
                    selection.setText("Disk " + folder + "   /   " + name, false);
                });
                list.addScrollViewChild(b);
            }
        } catch (IOException e) {
            report("Directory unavailable");
        }
    }

    private void dismiss() {
        if (prompt != null) prompt.removeSelf();
        prompt = null;
    }

    private void confirm(ServerPlayer player) {
        if (selected == null || prompt != null) return;
        final Target target;
        try {
            target = Target.read(selected);
        } catch (IOException e) {
            report("Missing file");
            return;
        }
        var modal = new UIElement().addClass("prompt");
        modal.addChildren(new Label().setText("Delete " + volume.relativize(selected) + "?", false),
                row(button("yes", "Confirm", who -> {
                    if (prompt != modal) return;
                    dismiss();
                    try {
                        if (target.delete()) {
                            report("Deleted " + ++deletes + " by " + who.getGameProfile().getName());
                            open(directory.getFileName().toString());
                        } else report("Conflict");
                    } catch (IOException e) {
                        report("Conflict");
                    }
                }), button("no", "Cancel", who -> dismiss())));
        prompt = modal;
        root.addChild(modal);
        ui.modal(modal);
    }

    /** Claim a fixture file before comparing it. A conflicting replacement is returned without overwriting a newer path. */
    private record Target(Path path, Object key, String text) {
        static Target read(Path path) throws IOException {
            var attributes = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile() || attributes.fileKey() == null) throw new IOException("Unverifiable file");
            return new Target(path, attributes.fileKey(), Files.readString(path));
        }

        boolean delete() throws IOException {
            var claimed = path.resolveSibling("." + UUID.randomUUID());
            Files.move(path, claimed, StandardCopyOption.ATOMIC_MOVE);
            try {
                var actual = read(claimed);
                if (!key.equals(actual.key) || !text.equals(actual.text)) return false;
                Files.delete(claimed);
                return true;
            } finally {
                if (Files.exists(claimed, LinkOption.NOFOLLOW_LINKS)) Files.move(claimed, path);
            }
        }
    }
}

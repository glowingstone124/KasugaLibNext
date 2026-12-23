package cn.kycraft.lattice.scripting.game.client;

import cn.kycraft.lattice.scene.SceneOverlay;
import cn.kycraft.lattice.scripting.game.ScriptFormDefinition;
import cn.kycraft.lattice.scripting.game.ScriptOverlay;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;
import java.util.function.BiConsumer;

/** Creates client-side script forms and overlays. */
public final class ScriptUiClient {
    private ScriptUiClient() {}

    /**
     * Opens a script form screen.
     *
     * @param definition the form definition
     * @param reply callback receiving cancellation state and submitted JSON
     * @return the local form handle
     */
    public static LocalForm open(ScriptFormDefinition definition, BiConsumer<Boolean, String> reply) {
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = ScriptGameClient.level();
        Screen previous = client.screen instanceof ScriptFormScreen form ? form.previous() : client.screen;
        UUID id = UUID.randomUUID();
        ScriptFormScreen screen = new ScriptFormScreen(id, previous, definition, reply);
        client.setScreen(screen);
        return new LocalForm(level, id, screen);
    }

    /**
     * Handle for a form screen opened by a script.
     *
     * @param level the client level where the form was opened
     * @param id the form identifier
     * @param screen the form screen
     */
    public record LocalForm(ClientLevel level, UUID id, ScriptFormScreen screen) {
        /**
         * Returns whether the form is closed or belongs to an old client level.
         *
         * @return whether the form is closed
         */
        public boolean isClosed() {
            if (level != ScriptGameClient.currentLevel()) close();
            return Minecraft.getInstance().screen != screen;
        }
        /** Closes the form when it is the active client screen. */
        public void close() {
            if (Minecraft.getInstance().screen == screen) screen.onClose();
        }
    }

    /**
     * Opens a client world overlay.
     *
     * @return the overlay view
     */
    public static ScriptOverlay.View overlay() { return new Overlay(ScriptGameClient.level(), SceneOverlay.open()); }

    private static final class Overlay implements ScriptOverlay.View {
        private final ClientLevel level;
        private final SceneOverlay overlay;
        private SceneOverlay.Track track;
        private boolean closed;
        private int prompts;

        private Overlay(ClientLevel level, SceneOverlay overlay) {
            this.level = level;
            this.overlay = overlay;
        }

        @Override public boolean isClosed() {
            if (level != ScriptGameClient.currentLevel()) close();
            return closed;
        }

        @Override public void prompt(Vec3 pos, String key, String label) {
            if (prompts >= 32) throw new IllegalStateException("Too many world prompts");
            overlay.prompt(pos, key, label).visible(true);
            prompts++;
        }

        @Override public void track(String title, String artist, String album, float duration) {
            track = overlay.track(title, artist, album, duration).visible(true);
        }

        @Override public void progress(float seconds, boolean visible) {
            if (track == null) throw new IllegalStateException("Overlay has no track");
            track.seconds(seconds).visible(visible);
        }

        @Override public void fade(float seconds) { overlay.fadeFromBlack(seconds); }

        @Override public void close() {
            if (closed) return;
            closed = true;
            overlay.close();
        }
    }
}

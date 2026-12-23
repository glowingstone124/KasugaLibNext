package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.world.phys.Vec3;

/** Controls a client-side overlay owned by a script package. */
public final class ScriptOverlay implements ReusableScriptHandle, ScriptHostResources.Resource {
    /** Client view implementation used by the overlay handle. */
    public interface View {
        /**
         * Returns whether the overlay view has closed.
         *
         * @return whether the view is closed
         */
        boolean isClosed();
        /**
         * Shows a world prompt.
         *
         * @param pos prompt position
         * @param key prompt key
         * @param label prompt label
         */
        void prompt(Vec3 pos, String key, String label);
        /**
         * Shows the current track metadata.
         *
         * @param title track title
         * @param artist track artist
         * @param album track album
         * @param duration track duration in seconds
         */
        void track(String title, String artist, String album, float duration);
        /**
         * Updates track progress visibility.
         *
         * @param seconds progress in seconds
         * @param visible whether the progress display is visible
         */
        void progress(float seconds, boolean visible);
        /**
         * Fades the overlay from black.
         *
         * @param seconds fade duration in seconds
         */
        void fade(float seconds);
        /** Closes the overlay view. */
        void close();
    }

    private final ScriptGame game;
    private final View view;

    ScriptOverlay(ScriptGame game, View view) {
        this.game = game;
        this.view = view;
    }

    /**
     * Shows a prompt at a world position.
     *
     * @param x prompt X coordinate
     * @param y prompt Y coordinate
     * @param z prompt Z coordinate
     * @param key prompt key
     * @param label prompt label
     * @param callback the callback receiving whether the prompt was shown
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void prompt(Number x, Number y, Number z, String key, String label, ScriptFunction callback)
            throws ScriptException {
        Vec3 pos = GameData.vector(x, y, z);
        if (key.length() > 12 || label.length() > 96) throw new IllegalArgumentException("Prompt text is too long");
        change(callback, () -> view.prompt(pos, key, label));
    }

    /**
     * Shows track metadata in the overlay.
     *
     * @param title track title
     * @param artist track artist
     * @param album track album
     * @param duration track duration in seconds
     * @param callback the callback receiving whether the track was shown
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void track(String title, String artist, String album, Number duration, ScriptFunction callback)
            throws ScriptException {
        float length = ScriptPhysicsWorld.positive(duration, 86_400, "Track duration");
        if (title.length() > 96 || artist.length() > 96 || album.length() > 96) throw new IllegalArgumentException("Track text is too long");
        change(callback, () -> view.track(title, artist, album, length));
    }

    /**
     * Updates track progress in the overlay.
     *
     * @param value progress in seconds
     * @param visible whether the progress display is visible
     * @param callback the callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void progress(Number value, boolean visible, ScriptFunction callback) throws ScriptException {
        float seconds = (float) GameData.coordinate(value);
        if (seconds < 0 || seconds > 86_400) throw new IllegalArgumentException("Invalid track progress");
        change(callback, () -> view.progress(seconds, visible));
    }

    /**
     * Fades the overlay from black.
     *
     * @param duration fade duration in seconds
     * @param callback the callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void fadeFromBlack(Number duration, ScriptFunction callback) throws ScriptException {
        float seconds = ScriptPhysicsWorld.positive(duration, 60, "Fade duration");
        change(callback, () -> view.fade(seconds));
    }

    /**
     * Closes the overlay.
     *
     * @param callback the callback receiving whether the overlay was closed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    private void change(ScriptFunction callback, Runnable action) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            action.run();
            return true;
        });
    }

    @Override public boolean isClosed() { return view.isClosed(); }
    @Override public void close() { view.close(); }
}

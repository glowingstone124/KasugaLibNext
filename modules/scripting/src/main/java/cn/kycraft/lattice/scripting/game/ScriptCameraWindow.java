package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;

import java.util.Map;

/** Script handle for a native camera preview window. */
public final class ScriptCameraWindow implements ReusableScriptHandle, ScriptHostResources.Resource {
    /** Backend window contract used by a script camera window handle. */
    public interface Window {
        /**
         * Tests whether the native window is closed.
         *
         * @return whether the native window is closed
         */
        boolean isClosed();
        /**
         * Returns the window size.
         *
         * @return width and height
         */
        int[] size();
        /**
         * Returns the number of published frames.
         *
         * @return published frame count
         */
        long frames();
        /**
         * Resizes the native window.
         *
         * @param width window width
         * @param height window height
         */
        void resize(int width, int height);
        /** Closes the native window. */
        void close();
    }

    private final ScriptGame game;
    private final ScriptCamera camera;
    private final Window window;

    ScriptCameraWindow(ScriptGame game, ScriptCamera camera, Window window) {
        this.game = game;
        this.camera = camera;
        this.window = window;
    }

    /**
     * Reads the preview window state.
     *
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            boolean closed = isClosed();
            int[] size = closed ? new int[2] : window.size();
            return Map.of("camera", camera.id(), "width", size[0], "height", size[1], "frames", (double) window.frames(), "closed", closed);
        });
    }

    /**
     * Resizes the preview window.
     *
     * @param width window width
     * @param height window height
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void resize(int width, int height, ScriptFunction done) throws ScriptException {
        if (width < 64 || width > 2048 || height < 64 || height > 2048) throw new IllegalArgumentException("Invalid preview window size");
        game.call(done, () -> {
            if (isClosed()) return false;
            window.resize(width, height);
            return true;
        });
    }

    /**
     * Closes and removes the preview window.
     *
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void remove(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    /**
     * Checks the preview's state. If the backing window is open but its camera has retired, this
     * check first closes the window.
     * @return the window's resulting closed state
     */
    @Override public boolean isClosed() {
        if (!window.isClosed() && camera.isClosed()) close();
        return window.isClosed();
    }

    /**
     * Closes the host preview. The owning camera and its other outputs remain independent.
     */
    @Override public void close() { window.close(); }
}

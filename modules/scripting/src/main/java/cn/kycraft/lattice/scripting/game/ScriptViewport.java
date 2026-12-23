package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;

import java.util.Map;

/** Script handle for displaying a camera in a screen region. */
public final class ScriptViewport implements ReusableScriptHandle, ScriptHostResources.Resource {
    /**
     * Screen-relative layout for a camera viewport.
     *
     * @param x the left edge as a fraction of screen width
     * @param y the top edge as a fraction of screen height
     * @param width the width as a fraction of screen width
     * @param height the height as a fraction of screen height
     * @param order the render order
     */
    public record Layout(double x, double y, double width, double height, int order) {
        static Layout parse(ScriptValue definition) throws ScriptException {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
            Layout layout = new Layout(options.numberInRange("x", 0, 0, 1), options.numberInRange("y", 0, 0, 1),
                    options.numberInRange("width", .5D, .01D, 1), options.numberInRange("height", .5D, .01D, 1),
                    options.integer("order", 0, -128, 128));
            if (layout.x + layout.width > 1 || layout.y + layout.height > 1) {
                throw new IllegalArgumentException("Viewport must fit inside the screen");
            }
            options.finish();
            return layout;
        }
    }

    /** Operations provided by a client-side viewport display. */
    public interface Display {
        /**
         * Returns the current layout.
         *
         * @return viewport layout
         */
        Layout layout();
        /**
         * Updates the layout.
         *
         * @param layout new viewport layout
         */
        void layout(Layout layout);
        /** Closes the display. */
        void close();
    }

    private final ScriptGame game;
    private final ScriptCamera camera;
    private final Display view;
    private boolean closed;

    ScriptViewport(ScriptGame game, ScriptCamera camera, Display view) {
        this.game = game;
        this.camera = camera;
        this.view = view;
    }

    /**
     * Reports the viewport layout and camera identifier.
     *
     * @param done callback receiving the viewport snapshot
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            Layout layout = view.layout();
            return Map.of("camera", camera.id(), "x", layout.x, "y", layout.y, "width", layout.width,
                    "height", layout.height, "order", layout.order, "closed", isClosed());
        });
    }

    /**
     * Updates the viewport layout.
     *
     * @param definition layout definition
     * @param done callback receiving whether the update was applied
     * @throws ScriptException if the definition or callback cannot be processed
     */
    @Api public void layout(ScriptValue definition, ScriptFunction done) throws ScriptException {
        Layout layout = Layout.parse(definition);
        game.call(done, () -> {
            if (isClosed()) return false;
            view.layout(layout);
            return true;
        });
    }

    /**
     * Closes the viewport.
     *
     * @param done callback receiving whether the viewport was closed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void remove(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() {
        if (!closed && camera.isClosed()) close();
        return closed;
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        view.close();
    }
}

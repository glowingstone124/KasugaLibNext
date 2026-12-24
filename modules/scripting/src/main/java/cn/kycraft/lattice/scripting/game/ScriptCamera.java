package cn.kycraft.lattice.scripting.game;

import com.mojang.serialization.JsonOps;
import cn.kycraft.lattice.rendering.output.FrameOutputMode;
import cn.kycraft.lattice.rendering.output.camera.CameraAnimationClip;
import cn.kycraft.lattice.rendering.output.camera.CameraAnimationPlayer;
import cn.kycraft.lattice.rendering.output.camera.CameraFollowSettings;
import cn.kycraft.lattice.rendering.output.camera.CameraProjection;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.game.client.ScriptCameraViewport;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** A package-owned client camera with preview, animation and frame-readback controls. */
public final class ScriptCamera implements ReusableScriptHandle, ScriptHostResources.Resource {
    /** Backend view contract used by a script camera. */
    public interface View {
        /**
         * Returns the stable view identifier.
         *
         * @return stable view identifier
         */
        String id();
        /**
         * Tests whether the view has been closed.
         *
         * @return whether the view has been closed
         */
        boolean isClosed();
        /**
         * Returns the current camera state snapshot.
         *
         * @return current camera state snapshot
         */
        Map<String, Object> snapshot();
        /**
         * Moves the view to an absolute world position.
         *
         * @param position absolute world position
         */
        void move(Vec3 position);
        /**
         * Rotates the view.
         *
         * @param yaw yaw in degrees
         * @param pitch pitch in degrees
         * @param roll roll in degrees
         */
        void rotate(float yaw, float pitch, float roll);
        /**
         * Replaces the projection configuration.
         *
         * @param projection projection configuration
         */
        void projection(CameraProjection projection);
        /**
         * Replaces the follow offset configuration.
         *
         * @param offsets follow offset configuration
         */
        void offsets(CameraFollowSettings offsets);
        /**
         * Replaces the render settings.
         *
         * @param settings render settings
         */
        void renderSettings(CameraRenderSettings settings);
        /**
         * Replaces the render filter.
         *
         * @param filter render filter
         */
        void filter(CameraRenderFilter filter);
        /**
         * Returns the animation player.
         *
         * @return animation player
         */
        CameraAnimationPlayer animation();
        /**
         * Opens a native preview window.
         *
         * @param title window title
         * @param width window width
         * @param height window height
         * @param mode frame output mode
         * @return native window handle
         */
        ScriptCameraWindow.Window window(String title, int width, int height, FrameOutputMode mode);
        /**
         * Pauses or resumes output.
         *
         * @param paused whether output is paused
         */
        void paused(boolean paused);
        /**
         * Requests the next frame.
         *
         * @param completion completion callback receiving the frame or failure
         */
        void capture(BiConsumer<Map<String, Object>, String> completion);
        /**
         * Subscribes to published frames.
         *
         * @param interval sampling interval
         * @param ready readiness predicate
         * @param listener frame listener
         * @return frame subscription
         */
        FrameFeed subscribe(int interval, BooleanSupplier ready, Consumer<Map<String, Object>> listener);
        /** Closes the view. */
        void close();
    }

    /** Subscription to periodic camera frame output. */
    public interface FrameFeed {
        /**
         * Tests whether the subscription has been closed.
         *
         * @return whether the subscription has been closed
         */
        boolean isClosed();
        /** Closes the subscription. */
        void close();
    }

    private final ScriptGame game;
    private final View view;
    private final List<ScriptCameraWindow> windows = new ArrayList<>();

    ScriptCamera(ScriptGame game, View view) {
        this.game = game;
        this.view = view;
    }

    /**
     * Identifies this output to preview windows, viewports and subscriptions.
     *
     * @return the backing view ID
     */
    @Api public String id() { return view.id(); }
    /**
     * Reads camera state and pose without reading back pixels.
     *
     * @param callback completion receiving id, type, state, frame, failure and a possibly absent
     * pose
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction callback) throws ScriptException { game.call(callback, view::snapshot); }

    /**
     * Requests an absolute world position, not a relative offset.
     *
     * @param x finite world X in blocks
     * @param y finite world Y in blocks
     * @param z finite world Z in blocks
     * @param callback completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void move(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 position = GameData.vector(x, y, z);
        change(callback, () -> view.move(position));
    }

    /**
     * Requests an absolute orientation in degrees.
     *
     * @param yaw yaw from -360 to 360
     * @param pitch pitch from -90 to 90
     * @param roll roll from -360 to 360
     * @param callback completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void rotate(Number yaw, Number pitch, Number roll, ScriptFunction callback) throws ScriptException {
        float y = angle(yaw, 360), p = angle(pitch, 90), r = angle(roll, 360);
        change(callback, () -> view.rotate(y, p, r));
    }

    /**
     * Replaces the view's output resolution and vertical field of view.
     *
     * @param definition fov in degrees (1–179), width and height in pixels (16–1024)
     * @param callback completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void projection(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        CameraProjection projection = ScriptCameras.projection(options);
        options.finish();
        change(callback, () -> view.projection(projection));
    }

    /**
     * Replaces rather than adds camera follow offsets.
     *
     * @param definition x/y/z within ±4096 blocks, yaw/pitch/roll and an optional followRotation
     * flag
     * @param callback completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void offsets(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        CameraFollowSettings settings = new CameraFollowSettings(options.number("x", 0, -4096, 4096),
                options.number("y", 0, -4096, 4096), options.number("z", 0, -4096, 4096),
                options.number("yaw", 0, -360, 360), options.number("pitch", 0, -90, 90),
                options.number("roll", 0, -360, 360), options.flag("followRotation", true));
        options.finish();
        change(callback, () -> view.offsets(settings));
    }

    /**
     * Pauses or resumes camera output. Pausing fails a pending one-shot capture.
     *
     * @param paused true to pause, false to resume
     * @param callback completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void paused(boolean paused, ScriptFunction callback) throws ScriptException {
        change(callback, () -> view.paused(paused));
    }

    /**
     * Replaces this view's options, not the global client graphics options.
     *
     * @param definition distance (2–16), quality (fast or fancy), mipmaps (0–4) and ambientOcclusion
     * @param callback completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void renderSettings(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        CameraRenderSettings settings = ScriptCameras.settings(options);
        options.finish();
        change(callback, () -> view.renderSettings(settings));
    }

    /**
     * Replaces this camera's rendering filter independently of its projection.
     *
     * @param definition all or godview preset, with optional block, entity and particle rules
     * @param callback completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void filter(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        CameraRenderFilter filter = ScriptCameraFilter.parse(GameData.object(definition));
        change(callback, () -> view.filter(filter));
    }

    /**
     * Loads and starts a camera clip with at most 256 keyframes per track.
     *
     * @param definition encoded camera animation clip
     * @param loop whether to repeat
     * @param callback completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void playAnimation(ScriptValue definition, boolean loop, ScriptFunction callback) throws ScriptException {
        CameraAnimationClip clip = CameraAnimationClip.CODEC.parse(JsonOps.INSTANCE, GameData.object(definition)).getOrThrow();
        for (CameraAnimationClip.Track track : clip.tracks()) {
            if (track.keyframes().size() > 256) throw new IllegalArgumentException("Too many camera keyframes");
            double limit = switch (track.channel()) {
                case X, Y, Z -> 30_000_000;
                case YAW, ROLL -> 360;
                case PITCH -> 90;
                case ZOOM -> 128;
            };
            for (CameraAnimationClip.Keyframe keyframe : track.keyframes()) {
                if (Math.abs(keyframe.value()) > limit) throw new IllegalArgumentException("Camera keyframe out of range: " + track.channel());
            }
        }
        change(callback, () -> view.animation().play(clip, loop));
    }

    /**
     * Reads playback state without moving the playhead.
     *
     * @param callback completion receiving clip (possibly null), time and playing
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void animation(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            CameraAnimationPlayer player = view.animation();
            CameraAnimationClip clip = player.currentClip();
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("clip", clip == null ? null : clip.id().toString());
            state.put("time", player.currentTime());
            state.put("playing", player.isPlaying());
            return state;
        });
    }

    /**
     * Stops animation playback without closing the camera.
     *
     * @param done completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void stopAnimation(ScriptFunction done) throws ScriptException { change(done, () -> view.animation().stop()); }
    /**
     * Pauses animation without pausing camera output.
     *
     * @param done completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void pauseAnimation(ScriptFunction done) throws ScriptException { change(done, () -> view.animation().pause()); }
    /**
     * Resumes animation independently of camera output.
     *
     * @param done completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void resumeAnimation(ScriptFunction done) throws ScriptException { change(done, () -> view.animation().resume()); }

    /**
     * Moves the animation playhead to the requested time.
     *
     * @param seconds finite, nonnegative time in seconds
     * @param done completion receiving true on success
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void seekAnimation(Number seconds, ScriptFunction done) throws ScriptException {
        float time = seconds.floatValue();
        if (!Float.isFinite(time) || time < 0) throw new IllegalArgumentException("Expected nonnegative camera animation time");
        change(done, () -> view.animation().seek(time));
    }

    /**
     * Opens a native preview window. At most two can be open for one camera.
     *
     * @param definition title, dimensions (64–2048 pixels), and mirror or offscreen_only mode
     * @param callback completion receiving the preview window handle
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void window(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        String title = options.string("title", "Lattice camera");
        if (title.isBlank() || title.length() > 128 || title.indexOf('\0') >= 0) throw new IllegalArgumentException("Invalid preview window title");
        int width = options.integer("width", 640, 64, 2048);
        int height = options.integer("height", 360, 64, 2048);
        FrameOutputMode mode = switch (options.string("mode", "mirror")) {
            case "mirror" -> FrameOutputMode.MIRROR;
            case "offscreen_only" -> FrameOutputMode.OFFSCREEN_ONLY;
            default -> throw new IllegalArgumentException("Unknown frame output mode");
        };
        options.finish();
        game.call(callback, () -> {
            requireOpen();
            windows.removeIf(ScriptCameraWindow::isClosed);
            if (windows.size() >= 2) throw new IllegalStateException("Camera already has two preview windows");
            ScriptCameraWindow output = new ScriptCameraWindow(game, this, view.window(title, width, height, mode));
            windows.add(output);
            game.hostResources.add(output);
            return output;
        });
    }

    /**
     * Requests the next published frame of a ready camera. Only one one-shot capture may be pending.
     *
     * @param callback completion receiving width, height, frame and rgbaBase64 or an error
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void capture(ScriptFunction callback) throws ScriptException {
        game.schedule(callback, completion -> {
            requireOpen();
            view.capture(completion::complete);
        });
    }

    /**
     * Samples published output. Frames skipped while readback or the listener is busy are not
     * replayed.
     *
     * @param interval select one frame every 1–120 published output frames
     * @param listener listener receiving a frame payload as in capture
     * @param callback completion receiving a removable frame subscription
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void watchFrames(int interval, ScriptFunction listener, ScriptFunction callback) throws ScriptException {
        if (interval < 1 || interval > 120) throw new IllegalArgumentException("Frame interval must be 1–120");
        ScriptGame.Callback frameListener = game.retain(listener);
        try {
            game.call(callback, () -> {
                try {
                    requireOpen();
                    ScriptFrameSubscription subscription = new ScriptFrameSubscription(game, this, interval, frameListener);
                    game.hostResources.add(subscription);
                    return subscription;
                } catch (RuntimeException failure) {
                    game.queueOnOwner(frameListener::close);
                    throw failure;
                }
            });
        } catch (ScriptException | RuntimeException failure) {
            frameListener.close();
            throw failure;
        }
    }

    /**
     * Displays the camera in a region of the screen rather than a native window.
     *
     * @param layout normalized x, y, width and height, and optional draw order; the entire rectangle
     * must fit
     * @param callback completion receiving the viewport handle
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void viewport(ScriptValue layout, ScriptFunction callback) throws ScriptException {
        ScriptViewport.Layout definition = ScriptViewport.Layout.parse(layout);
        game.call(callback, () -> {
            requireOpen();
            ScriptViewport viewport = new ScriptViewport(game, this, ScriptCameraViewport.open(id(), definition));
            game.hostResources.add(viewport);
            return viewport;
        });
    }

    /**
     * Closes the camera and its preview windows rather than pausing output.
     *
     * @param callback completion receiving whether the camera was removed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    /**
     * Checks the underlying camera's availability. The standard client implementation retires a
     * handle from an earlier level and treats closed and failed handles as unavailable.
     * @return whether the backing view is closed or retired
     */
    @Override public boolean isClosed() { return view.isClosed(); }
    /**
     * Closes this camera's tracked native preview windows and then its backing view. Runtime
     * cleanup failures are propagated after the remaining cleanup is attempted.
     * @throws RuntimeException if a window or view reports a runtime cleanup failure
     */
    @Override public void close() {
        RuntimeException failure = null;
        for (ScriptCameraWindow window : windows) {
            try { window.close(); }
            catch (RuntimeException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        windows.clear();
        try { view.close(); }
        catch (RuntimeException error) {
            if (failure == null) throw error;
            failure.addSuppressed(error);
        }
        if (failure != null) throw failure;
    }

    FrameFeed subscribe(int interval, BooleanSupplier ready, Consumer<Map<String, Object>> listener) {
        return view.subscribe(interval, ready, listener);
    }

    private void change(ScriptFunction callback, Runnable action) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            action.run();
            return true;
        });
    }

    private void requireOpen() {
        if (isClosed()) throw new IllegalStateException("Camera is closed");
    }

    private static float angle(Number source, float limit) {
        double angle = GameData.coordinate(source);
        if (Math.abs(angle) > limit) throw new IllegalArgumentException("Camera angle is out of range");
        return (float) angle;
    }
}

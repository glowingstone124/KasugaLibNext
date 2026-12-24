package cn.kycraft.lattice.rendering.output.camera;

import cn.kycraft.lattice.rendering.output.WorldCameraView;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Owns a camera source, a frame producer, and its receiver.
 * The lifecycle and mutable controls use the supplied thread check.
 * Closing or failing the camera retires its producer and output and runs its retirement callback.
 */
public final class OwnedCamera implements CameraHandle {
    /**
     * Producer side of an owned camera. This controls whether the camera produces
     * frames or receives them through a host subscription, and can expose a
     * failure cause and per-camera render settings.
     */
    public interface Producer extends AutoCloseable {
        /**
         * Enables or pauses frame production or the associated host subscription,
         * keeping the producer available for later use.
         *
         * @param enabled true to enable, false to pause
         */
        void setEnabled(boolean enabled);

        /**
         * Checks whether the producer has closed or been detached.
         *
         * @return true if the producer is no longer available to the owning camera
         */
        boolean isClosed();

        /**
         * Reports the failure cause when the producer recorded one.
         *
         * @return the cause, or an empty optional by default
         */
        default Optional<Throwable> failure() { return Optional.empty(); }

        /**
         * Reports current per-camera render settings when this producer exposes them.
         *
         * @return the settings, or an empty optional by default
         */
        default Optional<CameraRenderSettings> renderSettings() { return Optional.empty(); }

        /**
         * Applies render settings to a producer that supports per-camera configuration.
         *
         * @param settings the render settings to apply
         * @throws UnsupportedOperationException if the host supplies the render settings
         */
        default void updateRenderSettings(CameraRenderSettings settings) {
            throw new UnsupportedOperationException("This producer uses host render settings");
        }
    }

    /**
     * Frame receiver owned by a camera. A receiver that supports suspension can
     * pause delivery and resume it through the same output.
     */
    public interface Output extends AutoCloseable {
        /**
         * Checks whether the receiver has closed or been detached.
         *
         * @return true if the receiver is no longer available to the owning camera
         */
        boolean isClosed();

        /**
         * Enables or suspends delivery to this receiver while keeping it open.
         *
         * @param receiving true to receive frames, false to suspend delivery
         * @throws UnsupportedOperationException if this output cannot be suspended
         */
        default void setReceiving(boolean receiving) {
            throw new UnsupportedOperationException("Output cannot be suspended");
        }
    }

    private final String viewId;
    private final CameraType type;
    private final Producer producer;
    private final Output output;
    private final Runnable checkThread;
    private final Runnable onClosed;
    private final CameraAnimationPlayer animation;
    private CameraSource source;
    private CameraState state = CameraState.READY;
    private Throwable failure;

    /**
     * Creates a ready free camera driven by a live view supplier.
     *
     * @param viewId identifier of the rendered view
     * @param pose supplier of a non-null camera view
     * @param producer producer owned by this camera
     * @param output frame receiver owned by this camera
     * @param checkThread callback that checks the camera's owning thread
     * @param onClosed retirement callback run after the producer and output close attempts
     */
    public OwnedCamera(String viewId, Supplier<WorldCameraView> pose, Producer producer,
                       Output output, Runnable checkThread, Runnable onClosed) {
        this(viewId, new CameraSource.Free(pose), producer, output, checkThread, onClosed);
    }

    /**
     * Creates a ready camera with the behavior defined by its source.
     * A free source also creates an animation player for this camera.
     *
     * @param viewId identifier of the rendered view
     * @param source free, fixed, or host-player camera source
     * @param producer producer owned by this camera
     * @param output frame receiver owned by this camera
     * @param checkThread callback that checks the camera's owning thread
     * @param onClosed retirement callback run after the producer and output close attempts
     */
    public OwnedCamera(String viewId, CameraSource source, Producer producer,
                       Output output, Runnable checkThread, Runnable onClosed) {
        this.viewId = Objects.requireNonNull(viewId);
        this.source = Objects.requireNonNull(source);
        this.type = source.type();
        this.producer = Objects.requireNonNull(producer);
        this.output = Objects.requireNonNull(output);
        this.checkThread = Objects.requireNonNull(checkThread);
        this.onClosed = Objects.requireNonNull(onClosed);
        this.animation = source instanceof CameraSource.Free free
                ? new CameraAnimationPlayer(free.provider(), this::checkAccess) : null;
    }

    /**
     * Identifies the view associated with this camera.
     *
     * @return the configured view ID
     */
    public String viewId() { return viewId; }
    /**
     * Identifies which kind of source drives this camera.
     *
     * @return the camera type, independently of the lifecycle state
     */
    public CameraType type() { return type; }
    /**
     * Checks the lifecycle state and detects a detached producer or output.
     * Detachment retires the camera and records the producer's failure cause when available.
     *
     * @return the camera's current lifecycle state
     */
    public CameraState state() {
        checkThread.run();
        if (state != CameraState.CLOSED && state != CameraState.FAILED && (producer.isClosed() || output.isClosed()))
            fail(producer.failure().orElseGet(() -> new IllegalStateException("Camera producer or output was detached")));
        return state;
    }
    /**
     * Returns the recorded failure, including after a failed camera is closed.
     * Use {@link #state()} to check for newly detached resources.
     *
     * @return the failure cause, or an empty optional if none has been recorded
     */
    public Optional<Throwable> failure() { checkThread.run(); return Optional.ofNullable(failure); }

    /**
     * Samples the view at the end of the current tick, using a partial tick of one.
     *
     * @return the sampled world-space view
     * @throws IllegalStateException if this camera is closed or failed, or its fixed target is unavailable
     */
    public WorldCameraView samplePose() {
        return samplePose(1);
    }

    /**
     * Samples the view at a host interpolation fraction without advancing the animation clock.
     *
     * @param partialTick finite host interpolation fraction
     * @return the sampled world-space view
     * @throws IllegalArgumentException if the interpolation fraction is not finite
     * @throws IllegalStateException if this camera is closed or failed, or its fixed target is unavailable
     */
    public WorldCameraView samplePose(float partialTick) {
        return sampleAvailablePose(partialTick).orElseThrow(() -> new IllegalStateException("Follow target is unavailable"));
    }

    /**
     * Samples a view without advancing playback. An unavailable fixed target yields
     * an empty result and can recover on later samples. A runtime failure from a
     * pose provider instead retires the camera and is rethrown.
     *
     * @param partialTick finite host interpolation fraction
     * @return the sampled view, or an empty optional while a fixed target is unavailable
     * @throws IllegalArgumentException if the interpolation fraction is not finite
     * @throws IllegalStateException if the camera is closed or failed
     */
    public Optional<WorldCameraView> sampleAvailablePose(float partialTick) {
        checkThread.run();
        ensureUsable();
        if (!Float.isFinite(partialTick)) throw new IllegalArgumentException("Partial tick must be finite");
        try {
            WorldCameraView view = switch (source) {
                case CameraSource.Free ignored -> animation.sample(partialTick);
                case CameraSource.Player player -> Objects.requireNonNull(player.provider().sample(partialTick), "Player pose");
                case CameraSource.Fixed fixed -> {
                    var target = fixed.target().sample(partialTick);
                    yield target == null ? null : fixed.follow().apply(target, fixed.projection());
                }
            };
            return Optional.ofNullable(view);
        }
        catch (RuntimeException failure) { fail(failure); throw failure; }
    }

    /**
     * Samples the same view as {@link #samplePose()}.
     *
     * @return the world-space view at the end of the current tick
     * @throws IllegalStateException if this camera is closed or failed, or its fixed target is unavailable
     */
    public WorldCameraView pose() { return samplePose(); }
    /**
     * Returns the free camera's animation controls.
     *
     * @return the animation player owned by this camera
     * @throws UnsupportedOperationException if this camera is not free
     */
    public CameraAnimationPlayer animation() { checkAccess(); requireType(CameraType.FREE); return animation; }
    /**
     * Reads the producer's per-camera rendering settings when available.
     *
     * @return producer settings, or an empty optional for a player camera or a producer without these settings
     */
    public Optional<CameraRenderSettings> renderSettings() {
        checkAccess(); return type() == CameraType.PLAYER ? Optional.empty() : producer.renderSettings();
    }
    /**
     * Applies independent rendering settings through the camera's producer.
     *
     * @param settings new per-camera rendering settings
     * @throws UnsupportedOperationException if this camera or its producer uses host rendering settings
     */
    public void updateRenderSettings(CameraRenderSettings settings) {
        checkAccess(); Objects.requireNonNull(settings);
        if (type() == CameraType.PLAYER) throw new UnsupportedOperationException("Player camera uses host render settings");
        producer.updateRenderSettings(settings);
    }

    /**
     * Replaces the vertical field of view and framebuffer dimensions.
     * A fixed camera keeps its target and follow settings. A free camera captures
     * its current position and angles and replaces its provider, stopping its playback.
     *
     * @param projection projection to apply
     * @throws UnsupportedOperationException if this is a player camera
     */
    public void setProjection(CameraProjection projection) {
        checkAccess(); Objects.requireNonNull(projection);
        if (source instanceof CameraSource.Fixed fixed)
            source = new CameraSource.Fixed(fixed.target(), projection, fixed.follow());
        else { requireType(CameraType.FREE); updatePose(projection.apply(pose())); }
    }
    /**
     * Changes the vertical field of view while preserving framebuffer dimensions.
     * Follows the same fixed- and free-camera behavior as {@link #setProjection(CameraProjection)}.
     *
     * @param degrees finite vertical angle in degrees, strictly between zero and 180
     * @throws IllegalArgumentException if the angle is outside those bounds
     * @throws UnsupportedOperationException if this is a player camera
     */
    @Override public void setVerticalFov(float degrees) {
        checkAccess();
        if (source instanceof CameraSource.Fixed fixed) setProjection(fixed.projection().withVerticalFov(degrees));
        else CameraHandle.super.setVerticalFov(degrees);
    }
    /**
     * Adjusts optical magnification relative to the current field of view, preserving framebuffer dimensions.
     * Applies the resulting projection through {@link #setProjection(CameraProjection)}.
     *
     * @param factor finite positive optical magnification
     * @throws IllegalArgumentException if the factor is not finite or not positive
     * @throws UnsupportedOperationException if this is a player camera
     */
    @Override public void zoom(double factor) {
        checkAccess();
        if (source instanceof CameraSource.Fixed fixed) setProjection(fixed.projection().zoom(factor));
        else CameraHandle.super.zoom(factor);
    }
    /**
     * Returns the configured fixed-camera target without sampling it.
     *
     * @return the configured target, or an empty optional for a free or player camera
     */
    public Optional<CameraTarget> followTarget() {
        checkAccess(); return source instanceof CameraSource.Fixed fixed ? Optional.of(fixed.target()) : Optional.empty();
    }
    /**
     * Reads the settings used when sampling this fixed camera's target.
     *
     * @return the configured world-space offsets and rotation policy
     * @throws UnsupportedOperationException if this camera is not fixed
     */
    public CameraFollowSettings followSettings() { checkAccess(); requireType(CameraType.FIXED); return ((CameraSource.Fixed) source).follow(); }
    /**
     * Replaces the fixed camera's target, retaining its projection and follow settings.
     * The new target is sampled when a view is requested.
     *
     * @param target replacement follow target
     * @throws UnsupportedOperationException if this camera is not fixed
     */
    public void follow(CameraTarget target) {
        checkAccess(); requireType(CameraType.FIXED);
        var fixed = (CameraSource.Fixed) source;
        source = new CameraSource.Fixed(target, fixed.projection(), fixed.follow());
    }
    /**
     * Replaces the fixed camera's world-space offsets and rotation policy,
     * retaining the target and projection.
     *
     * @param settings new follow settings
     * @throws UnsupportedOperationException if this camera is not fixed
     */
    public void updateFollowSettings(CameraFollowSettings settings) {
        checkAccess(); requireType(CameraType.FIXED);
        var fixed = (CameraSource.Fixed) source;
        source = new CameraSource.Fixed(fixed.target(), fixed.projection(), settings);
    }

    /**
     * Advances the free camera's animation when the camera is ready.
     * A camera following an external timeline does not advance that timeline itself.
     *
     * @param dt elapsed time in seconds, finite and non-negative for active animation
     * @throws IllegalArgumentException if advancing animation with an invalid elapsed time
     */
    public void tick(float dt) {
        checkThread.run();
        if (state() == CameraState.READY && animation != null) animation.tick(dt);
    }

    /**
     * Replaces the free camera's live pose supplier and stops this camera's current playback.
     *
     * @param pose supplier of the non-null view used for later samples
     * @throws UnsupportedOperationException if this camera is not free
     */
    public void updatePose(Supplier<WorldCameraView> pose) {
        checkAccess(); requireType(CameraType.FREE); animation.updatePose(pose);
        source = new CameraSource.Free(pose);
    }
    /**
     * Requests frame delivery to the primary output without changing the camera's lifecycle state.
     *
     * @param enabled true to receive frames, false to suspend delivery
     * @throws UnsupportedOperationException if the output does not support suspension
     */
    @Override public void setOutputEnabled(boolean enabled) {
        checkAccess();
        output.setReceiving(enabled);
    }
    /**
     * Disables the producer and enters {@link CameraState#PAUSED}, retaining the camera
     * and its output. This camera stops advancing its own animation through {@link #tick(float)}.
     *
     * @throws IllegalStateException if the camera is closed or failed
     */
    public void pause() {
        checkThread.run(); ensureUsable(); producer.setEnabled(false); state = CameraState.PAUSED;
    }
    /**
     * Enables the producer and enters {@link CameraState#READY}.
     *
     * @throws IllegalStateException if the camera is closed or failed
     */
    public void resume() {
        checkThread.run(); ensureUsable(); producer.setEnabled(true); state = CameraState.READY;
    }

    /**
     * Records the first failure and retires a camera that has not failed or closed.
     * Cleanup exceptions are suppressed on the supplied cause.
     *
     * @param cause the failure to record
     */
    public void fail(Throwable cause) {
        checkThread.run();
        if (state == CameraState.CLOSED || state == CameraState.FAILED) return;
        failure = Objects.requireNonNull(cause);
        state = CameraState.FAILED;
        try { release(); } catch (Exception cleanup) { if (cleanup != cause) cause.addSuppressed(cleanup); }
    }

    /**
     * Marks the camera closed and releases its resources once.
     * It attempts to close both the producer and output and run the retirement callback
     * even when one of these operations throws an exception.
     *
     * @throws Exception the first cleanup exception, with any later exceptions suppressed on it
     */
    public void close() throws Exception {
        checkThread.run();
        if (state == CameraState.CLOSED) return;
        CameraState previous = state;
        state = CameraState.CLOSED;
        if (previous != CameraState.FAILED) release();
    }

    private void ensureUsable() {
        if (state == CameraState.CLOSED || state == CameraState.FAILED)
            throw new IllegalStateException("Camera is " + state, failure);
    }

    private void checkAccess() { checkThread.run(); ensureUsable(); }
    private void requireType(CameraType type) {
        if (type() != type) throw new UnsupportedOperationException("Operation requires " + type + " camera; current type is " + type());
    }

    private void release() throws Exception {
        source = null;
        if (animation != null) animation.detach();
        Exception first = null;
        try { producer.close(); } catch (Exception failure) { first = failure; }
        try { output.close(); } catch (Exception failure) {
            if (first == null) first = failure; else if (failure != first) first.addSuppressed(failure);
        }
        try { onClosed.run(); } catch (RuntimeException failure) {
            if (first == null) first = failure; else if (failure != first) first.addSuppressed(failure);
        }
        if (first != null) throw first;
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationLibrary;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationPlayer;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationTimeline;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Plays clips from a model's animation library or applies a static pose to one instance.
 *
 * <p>Get the controller from {@link ModelInstance#getPosing()}. Use {@link #play(String, boolean)}
 * for an independent clock or {@link #follow(String, AnimationTimeline)} to synchronize with other
 * targets. Selecting a clip or pose installs a {@link ModelPoseBinding}; model ticks and render
 * samples then drive the controller through that slot.
 */
public final class ModelPosing implements RebindablePoseDriver {
    private ModelInstance instance;
    private final AnimationPlayer<AnimationLibrary.Clip<?>> player;

    /**
     * Creates an idle posing controller for an instance. The pose slot is acquired when a clip or
     * static pose is selected.
     *
     * @param instance non-null model instance to pose
     */
    public ModelPosing(ModelInstance instance) {
        this.instance = Objects.requireNonNull(instance, "instance");
        player = new AnimationPlayer<>(instance);
    }

    /**
     * Checks the currently associated model's animation library.
     *
     * @param name exact registered clip name
     * @return whether that name is present
     */
    public boolean hasClip(String name) { return instance.getModel().getAnimations().contains(name); }
    /**
     * Returns the destination of this controller's pose writes.
     *
     * @return the associated instance, including any replacement supplied by rebind
     */
    public ModelInstance model() { return instance; }
    /**
     * Returns the selected named clip even when paused or holding its final pose.
     *
     * @return the clip name, or {@code null} before a clip is selected or for a static pose
     */
    public String currentClip() {
        var clip = player.currentData();
        return clip == null ? null : clip.name();
    }

    /**
     * Starts a named clip at time zero and normal speed on the instance's own clock, and installs
     * this controller in the pose slot. A one-shot keeps its final pose until it is replaced.
     *
     * @param name exact registered clip name
     * @param loop whether to repeat the clip
     * @return {@code true} if selected, or {@code false} if the name is absent and playback is unchanged
     */
    public boolean play(String name, boolean loop) {
        var clip = instance.getModel().getAnimations().get(name);
        if (clip == null) return false;
        player.play(AnimationLibrary.SAMPLER, clip, loop);
        installDriver();
        return true;
    }

    /**
     * Selects a named clip and installs this controller as a follower of a shared clock.
     *
     * <p>The timeline's owner advances it; this controller reads the published clock state.
     * Pause, resume, seek, and speed changes made through this controller also affect other
     * followers of the same timeline.
     *
     * @param name exact registered clip name
     * @param timeline non-null external timeline, which can start after selection
     * @return {@code true} if selected, or {@code false} if the name is absent and playback is unchanged
     * @throws IllegalArgumentException if the clip exists and the timeline is this controller's own clock
     */
    public boolean follow(String name, AnimationTimeline timeline) {
        var clip = instance.getModel().getAnimations().get(name);
        if (clip == null) return false;
        player.follow(AnimationLibrary.SAMPLER, clip, timeline);
        installDriver();
        return true;
    }

    /**
     * Selects a constant pose and installs this controller so the next render sample writes it.
     * Replaces the current clip or shared-clock subscription.
     *
     * @param pose non-null pose to write
     */
    public void pose(Pose pose) {
        player.play(AnimationLibrary.SAMPLER, AnimationLibrary.pose(pose), false);
        installDriver();
    }

    /**
     * Replaces playback with an empty pose so this driver releases its bone, morph, and IK
     * contributions. The controller stays installed and any previously followed timeline
     * continues under its own owner.
     */
    public void stop() { pose(Pose.empty()); }
    /** Pauses at the current clock time, pausing the shared timeline when following one. */
    public void pause() { player.pause(); }
    /** Resumes the active clock unless its one-shot playback is already at the endpoint. */
    public void resume() { player.resume(); }
    /**
     * Sets elapsed clock time without interpolating from the old position. A one-shot clamps
     * at its endpoint, and a paused clock stays paused. When following, seeks the shared clock.
     *
     * @param seconds finite, non-negative elapsed time in seconds
     * @throws IllegalArgumentException if the time is negative or not finite
     */
    public void seek(float seconds) { player.seek(seconds); }
    /**
     * Sets the active clock's rate without resetting time. When following, sets the shared
     * timeline's rate. A rate of zero holds time while preserving the playing flag.
     *
     * @param speed finite, non-negative speed multiplier, with one for normal speed
     * @throws IllegalArgumentException if the rate is negative or not finite
     */
    public void setSpeed(float speed) { player.setSpeed(speed); }
    /**
     * Reports the active clock's playing flag.
     *
     * @return {@code true} while the clock is marked playing, including at zero speed
     */
    public boolean isPlaying() { return player.isPlaying(); }
    /**
     * Returns elapsed clock time, without wrapping it to the current loop iteration.
     *
     * @return elapsed seconds, or zero before clock playback starts
     */
    public float currentTime() { return player.currentTime(); }
    /**
     * Exposes the effective playback clock for observers and followers.
     *
     * @return the followed timeline, the owned clock view for independent clips or static poses,
     *         or {@code null} before a clip or pose is selected
     */
    public AnimationTimeline timeline() { return player.timeline(); }
    /**
     * Advances the standalone clock and commits poses on the host tick. Negative or non-finite
     * deltas are ignored; a shared timeline advances through its owner instead.
     *
     * @param dt elapsed host time in seconds
     */
    @Override public void tick(float dt) { player.tick(dt); }
    /**
     * Writes the interpolated pose from committed state without advancing playback.
     *
     * @param partialTick finite interpolation fraction, clamped to zero through one during sampling
     * @throws IllegalArgumentException if the fraction is not finite while a clip or pose is attached
     */
    @Override public void sample(float partialTick) { player.sample(partialTick); }

    /**
     * Retargets pose writes to a replacement model and resolves named clips in its library.
     *
     * <p>A matching clip keeps its effective clock; a shorter standalone one-shot can clamp
     * elapsed time at its new endpoint. An existing static pose is carried over. If the named
     * clip is absent or no clock snapshot is available, the controller selects an empty pose.
     * To move the installed pose slot as well, call {@link ModelPoseBinding#rebind(ModelInstance)}
     * on the binding rather than invoking this source hook directly.
     *
     * @param fresh non-null replacement instance
     */
    @Override public void rebind(ModelInstance fresh) {
        Objects.requireNonNull(fresh);
        var current = player.currentData();
        var timeline = player.timeline();
        var clock = timeline == null ? null : timeline.snapshot();
        AnimationLibrary.Clip<?> replacement = current == null ? null : current.name() == null ? current
                : fresh.getModel().getAnimations().get(current.name());
        instance = fresh;
        if (replacement == null || clock == null) {
            player.rebind(fresh);
            player.play(AnimationLibrary.SAMPLER, AnimationLibrary.pose(Pose.empty()), false);
        } else {
            player.rebind(fresh, AnimationLibrary.SAMPLER, replacement);
        }
    }

    /** Installs this source through the common binding. */
    private void installDriver() {
        ModelPoseBinding.install(instance, this);
    }
}

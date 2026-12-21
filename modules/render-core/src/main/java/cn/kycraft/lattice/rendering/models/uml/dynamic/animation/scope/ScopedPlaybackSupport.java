package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationTimeline;

/**
 * Shared timing and lifecycle operations for scoped pose playback adapters.
 */
public final class ScopedPlaybackSupport {

    private ScopedPlaybackSupport() {}

    /**
     * Submits elapsed host time as a game tick to the scope's fixed-step policy.
     *
     * <p>A successful request can accumulate time for a later step or drop excess catch-up steps.
     * An aborted request can still have committed earlier steps from the same advance.
     *
     * @param scope open managed scope to advance
     * @param deltaSeconds finite, non-negative elapsed host time in seconds
     * @return whether the scope completed the request without reporting it aborted
     * @throws IllegalArgumentException if the delta is negative or non-finite
     * @throws IllegalStateException if the scope is closed or already advancing
     */
    public static boolean advance(ManagedAnimationScope scope, float deltaSeconds) {
        ScopeAdvanceResult result = scope.advance(
                new ScopeAdvance(deltaSeconds, ScopeAdvanceCause.GAME_TICK));
        return !result.aborted();
    }

    /**
     * Detects when an external clock update starts a new render-history interval.
     *
     * <p>Compares the stored elapsed-time endpoints directly, before calculating clip-local
     * sample time. An ordinary loop wrap with matching elapsed endpoints stays continuous.
     *
     * @param previous previously accepted clock snapshot, or {@code null} for the first update
     * @param current current clock snapshot
     * @return whether there is no prior snapshot, the current interval has equal endpoints, or
     *         the previous interval's end differs from the current interval's start
     */
    public static boolean isDiscontinuity(
            AnimationTimeline.Snapshot previous,
            AnimationTimeline.Snapshot current
    ) {
        return previous == null
                || current.previous() == current.seconds()
                || previous.seconds() != current.previous();
    }

    /**
     * Calculates the elapsed-time cutoff for retaining render samples during the next advance.
     *
     * @param snapshot clock state whose previous endpoint begins the interpolation interval
     * @return the previous endpoint in seconds, minus one clip duration for looping playback;
     *         the cutoff can be negative early in a loop
     */
    public static double retainedStart(AnimationTimeline.Snapshot snapshot) {
        return snapshot.loop()
                ? snapshot.previous() - snapshot.duration()
                : snapshot.previous();
    }

    /**
     * Validates and normalizes a playback duration in seconds.
     *
     * @param duration candidate duration supplied by the animation source
     * @return the duration clamped to zero for negative finite inputs
     * @throws IllegalArgumentException if the duration is not finite
     */
    public static float validatedDuration(float duration) {
        if (!Float.isFinite(duration)) {
            throw new IllegalArgumentException("Animation duration must be finite");
        }
        return Math.max(0.0f, duration);
    }

    /**
     * Closes a playback scope when one is attached.
     *
     * @param scope scope to close, or {@code null} when there is nothing to release
     * @throws RuntimeException if closing the supplied scope fails
     */
    public static void close(ManagedAnimationScope scope) {
        if (scope != null) {
            scope.close();
        }
    }
}

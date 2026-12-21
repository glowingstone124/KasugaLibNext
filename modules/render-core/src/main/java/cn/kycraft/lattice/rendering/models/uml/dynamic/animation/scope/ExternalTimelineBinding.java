package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationTimeline;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Tracks an external playback clock, its observer registration, and the snapshot accepted by
 * the playback adapter.
 *
 * <p>Use {@link #subscribe} to receive future clock notifications and {@link #swap} to store
 * the snapshot the adapter accepts. While subscribed, the external clock takes precedence
 * over standalone playback.
 */
public final class ExternalTimelineBinding implements AutoCloseable {

    private AnimationTimeline timeline;
    private AnimationTimeline.Snapshot snapshot;
    private AutoCloseable registration;
    private long generation;

    /**
     * Replaces the subscription and clears the stored snapshot before observing the new clock.
     *
     * <p>The observer receives future notifications synchronously on the notifying thread.
     * To initialize from an already-running clock, separately read
     * {@link AnimationTimeline#snapshot()} and pass it through the adapter's snapshot handler.
     * The subscription passes notifications to the observer; the adapter stores the state
     * it accepts with {@link #swap}.
     *
     * @param nextTimeline non-null external clock to follow
     * @param observer non-null callback for clock notifications, which may include null snapshots
     */
    public synchronized void subscribe(
            AnimationTimeline nextTimeline,
            Consumer<AnimationTimeline.Snapshot> observer
    ) {
        Objects.requireNonNull(nextTimeline, "timeline");
        Objects.requireNonNull(observer, "observer");
        clear();
        long subscribedGeneration = generation;
        timeline = nextTimeline;
        registration = nextTimeline.observe(snapshot ->
                deliver(subscribedGeneration, observer, snapshot));
    }

    /**
     * Updates the stored snapshot while leaving the clock subscription in place.
     *
     * @param next immutable snapshot to store, or {@code null} to clear the stored state
     * @return the previously stored snapshot, or {@code null} if absent
     */
    public synchronized AnimationTimeline.Snapshot swap(AnimationTimeline.Snapshot next) {
        AnimationTimeline.Snapshot previous = snapshot;
        snapshot = next;
        return previous;
    }

    /**
     * Reads the adapter's stored snapshot.
     *
     * @return the snapshot supplied to {@link #swap}, or {@code null} when none is stored
     */
    public synchronized AnimationTimeline.Snapshot snapshot() {
        return snapshot;
    }

    /**
     * Reads the external clock currently bound to this adapter.
     *
     * @return the subscribed clock, or {@code null} if detached
     */
    public synchronized AnimationTimeline timeline() {
        return timeline;
    }

    /**
     * Selects the clock to expose to callers. An attached external clock wins even while idle.
     *
     * @param fallback standalone clock, or {@code null} if unavailable
     * @param fallbackActive whether the standalone clock may be exposed
     * @return the external clock if attached, the fallback if active, or {@code null}
     */
    public AnimationTimeline effectiveTimeline(AnimationTimeline fallback, boolean fallbackActive) {
        AnimationTimeline external = timeline();
        return external != null ? external : fallbackActive ? fallback : null;
    }

    /**
     * Reads the playback flag of the stored external snapshot while a clock is attached.
     * An attached clock without a stored snapshot reports idle.
     *
     * @param fallbackActive whether standalone playback is active
     * @param fallbackPlaying whether standalone playback is playing
     * @return whether the stored external snapshot is playing when attached, or whether both
     *         standalone flags are set when detached
     */
    public boolean isPlaying(boolean fallbackActive, boolean fallbackPlaying) {
        AnimationTimeline external = timeline();
        if (external == null) {
            return fallbackActive && fallbackPlaying;
        }
        AnimationTimeline.Snapshot current = snapshot();
        return current != null && current.playing();
    }

    /**
     * Detaches the observer and clears the clock and snapshot references.
     *
     * <p>Notifications from superseded registrations are ignored. The external clock keeps
     * its own playback state and this binding can subscribe again.
     */
    public synchronized void clear() {
        generation++;
        AutoCloseable current = registration;
        registration = null;
        timeline = null;
        snapshot = null;
        if (current != null) {
            try {
                current.close();
            } catch (Exception ignored) {
                // Timeline observers are in-memory registrations.
            }
        }
    }

    /**
     * Releases the current subscription as in {@link #clear}. The binding remains available for
     * a later subscription.
     */
    @Override
    public void close() {
        clear();
    }

    private synchronized void deliver(
            long subscribedGeneration,
            Consumer<AnimationTimeline.Snapshot> observer,
            AnimationTimeline.Snapshot next
    ) {
        if (subscribedGeneration != generation || timeline == null) {
            return;
        }
        observer.accept(next);
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic.multiplexer;

/**
 * Holds one owner’s current variant and in-progress cross-fade. A shared {@link Multiplexer} definition can advance separate instances of this state independently.
 *
 * @param <V> concrete variant type stored in the state
 */
public final class MuxState<V extends Variant<V>> {

    private V current;
    private V transitionFrom;
    private V transitionTo;
    private float elapsed;
    private float duration;

    /**
     * Starts settled at the supplied node, with no transition in progress.
     *
     * @param initial node used for the current, source and destination views until the first switch
     */
    public MuxState(V initial) {
        this.current = initial;
    }

    /**
     * Returns the settled node. During a cross-fade this remains the source until the fade completes.
     *
     * @return current settled handle
     */
    public V current() {
        return current;
    }

    /**
     * Reports whether the state currently has a cross-fade destination.
     *
     * @return true while a transition is in progress
     */
    public boolean inTransition() {
        return transitionTo != null;
    }

    /**
     * Returns the source used to render this blend.
     *
     * @return source node during a cross-fade, otherwise the current node
     */
    public V from() {
        return transitionFrom != null ? transitionFrom : current;
    }

    /**
     * Returns the destination used to render this blend.
     *
     * @return destination during a cross-fade, otherwise the current node
     */
    public V to() {
        return transitionTo != null ? transitionTo : current;
    }

    /**
     * Returns the fraction of the transition already elapsed. With nonnegative deltas it moves from zero to one; a settled state returns one.
     *
     * @return elapsed time divided by fade duration, capped at one, or one when settled
     */
    public float alpha() {
        return duration <= 0f ? 1f : Math.min(1f, elapsed / duration);
    }

    void startTransition(V from, V to, float durationSeconds) {
        this.transitionFrom = from;
        this.transitionTo = to;
        this.duration = durationSeconds;
        this.elapsed = 0f;
    }

    void advance(float dt) {
        this.elapsed += dt;
    }

    boolean transitionDone() {
        return duration <= 0f || elapsed >= duration;
    }

    void commitTransition() {
        this.current = transitionTo;
        this.transitionFrom = null;
        this.transitionTo = null;
        this.elapsed = 0f;
        this.duration = 0f;
    }

    /** Instant switch (used when a transition's cross-fade is <= 0). */
    void setCurrentInstant(V variant) {
        this.current = variant;
    }
}

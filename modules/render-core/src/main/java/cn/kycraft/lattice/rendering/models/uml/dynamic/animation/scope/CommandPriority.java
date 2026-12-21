package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Priority categories for playback command producers.
 *
 * <p>{@link CommandTransaction} visits higher weights first and favors higher weights when
 * selecting among competing writes to the same scalar field. At equal weight, the
 * {@link CommandEnvelope} ordinals and request ID determine the order and conflict winner.
 */
public enum CommandPriority {
    /** Derived commands, with weight 0. */
    DERIVED(0),
    /** Commands emitted by event handling, with weight 100. */
    EVENT_HANDLER(100),
    /** Commands proposed by an animation controller, with weight 200. */
    CONTROLLER(200),
    /** Commands supplied by a platform host, with weight 300. */
    HOST(300),
    /** System commands, with the highest weight of 400. */
    SYSTEM(400);

    private final int weight;

    CommandPriority(int weight) {
        this.weight = weight;
    }

    /**
     * Returns the numeric priority used to order envelopes and choose scalar winners.
     *
     * @return the weight for this priority, from 0 for derived through 400 for system
     */
    public int weight() {
        return weight;
    }
}

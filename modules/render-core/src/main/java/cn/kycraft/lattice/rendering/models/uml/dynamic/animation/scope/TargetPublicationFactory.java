package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Converts successive target outputs into immutable publications with continuity metadata.
 *
 * <p>Use one factory per binding. Create the proposed state from the last accepted output,
 * then commit the state after the endpoint accepts its publication.
 *
 * @param <O> immutable, target-specific output type
 */
public final class TargetPublicationFactory<O> {

    private O previousOutput;
    private boolean hasPreviousOutput;

    /**
     * Creates a proposed state without moving the accepted-output history.
     *
     * <p>An inactive output yields a clear state with reason {@code "inactive"}. For an active
     * output, a fresh history or a seek selects {@link Continuity#SNAP} first. Otherwise a
     * non-null continuity returned by {@link TargetContinuityHint} takes precedence. The
     * default holds the current output for a zero time delta and interpolates otherwise.
     *
     * @param context evaluation context for the current logical step
     * @param currentOutput non-null immutable output when active; ignored when inactive
     * @param active whether the endpoint has an output to publish
     * @return proposed active or cleared state for the endpoint
     */
    public OutputState<O> create(
            TargetEvaluationContext context,
            O currentOutput,
            boolean active
    ) {
        Objects.requireNonNull(context, "context");

        if (!active) {
            return new OutputState.Cleared<>("inactive");
        }
        Objects.requireNonNull(currentOutput, "currentOutput");

        O previous = hasPreviousOutput ? previousOutput : null;
        Continuity continuity;
        if (!hasPreviousOutput || context.timeStep().discontinuity() == TemporalDiscontinuity.SEEK) {
            continuity = Continuity.SNAP;
        } else if (currentOutput instanceof TargetContinuityHint hint
                && hint.continuityHint() != null) {
            continuity = hint.continuityHint();
        } else if (context.timeStep().deltaSeconds() == 0.0) {
            continuity = Continuity.HOLD_CURRENT;
        } else {
            continuity = Continuity.INTERPOLATE;
        }

        return new OutputState.Active<>(previous, currentOutput, continuity);
    }

    /**
     * Advances the history after the endpoint accepts the publication.
     *
     * <p>An active state supplies its current output as the next previous output.
     * A cleared state resets that history so the next active state starts with a snap.
     *
     * @param publishedState non-null state accepted by the endpoint
     */
    public void commit(OutputState<O> publishedState) {
        Objects.requireNonNull(publishedState, "publishedState");
        if (publishedState instanceof OutputState.Active<O> active) {
            previousOutput = active.currentOutput();
            hasPreviousOutput = true;
        } else {
            previousOutput = null;
            hasPreviousOutput = false;
        }
    }
}

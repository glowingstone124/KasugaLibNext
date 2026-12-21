package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Output state for one target address and the logical revision that produced it.
 *
 * <p>An {@link OutputState.Active} supplies output for render sampling; an
 * {@link OutputState.Cleared} asks the target to remove its output. When a newer update for
 * the target fails, {@link TargetRegistry} can keep the last accepted publication in its
 * render batch with that publication's original revision.
 *
 * @param <O> target-specific immutable output type
 * @param ref stable address of the receiving target
 * @param revision non-negative revision that produced this target state
 * @param outputState active output or explicit clear for this target
 */
public record TargetPublication<O>(
        AnimationTargetRef ref,
        long revision,
        OutputState<O> outputState) {

    /**
     * Records the supplied target reference and output state. Pass an immutable output
     * payload for sharing between logical publication and render sampling.
     *
     * @param ref non-null receiving target address
     * @param revision non-negative logical revision
     * @param outputState non-null state retained by reference
     * @throws NullPointerException if the address or output state is null
     * @throws IllegalArgumentException if the revision is negative
     */
    public TargetPublication {
        Objects.requireNonNull(ref, "ref");
        if (revision < 0) {
            throw new IllegalArgumentException("revision must be non-negative");
        }
        Objects.requireNonNull(outputState, "outputState");
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * A target publication's active output or explicit clear state.
 *
 * @param <O> target-specific immutable output type
 */
public sealed interface OutputState<O> permits OutputState.Active, OutputState.Cleared {

    /**
     * A live output carrying the values and continuity for render sampling.
     *
     * @param <O> target-specific immutable output type
     * @param previousOutput last accepted live output, or {@code null} for a fresh history
     * @param currentOutput immutable output for the publication's logical revision
     * @param continuity how rendering should combine the previous and current outputs
     */
    record Active<O>(
            @Nullable O previousOutput,
            O currentOutput,
            Continuity continuity) implements OutputState<O> {

        /**
         * Creates an active state retaining the supplied output references.
         *
         * @param previousOutput previous accepted output, if present
         * @param currentOutput non-null current output
         * @param continuity non-null sampling continuity
         */
        public Active {
            Objects.requireNonNull(currentOutput, "currentOutput");
            Objects.requireNonNull(continuity, "continuity");
        }
    }

    /**
     * Explicit removal of this target's output.
     *
     * @param <O> output type of the target whose slot is being cleared
     * @param reason diagnostic reason carried with the removal
     */
    record Cleared<O>(String reason) implements OutputState<O> {

        /**
         * Creates a clear state with the supplied diagnostic text.
         *
         * @param reason non-null, non-blank diagnostic reason
         * @throws IllegalArgumentException if the reason is blank
         */
        public Cleared {
            Objects.requireNonNull(reason, "reason");
            if (reason.isBlank()) {
                throw new IllegalArgumentException("clear reason must not be blank");
            }
        }
    }
}

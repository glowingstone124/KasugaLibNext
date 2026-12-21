package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Computes one target's logical output for a committed scope state.
 *
 * <p>A managed scope invokes its evaluators with the step's frozen inputs and the playback views
 * resolved after applying that step's commands. Frame-only inputs and interpolation are supplied
 * later to the endpoint through {@link RenderSampleContext}.
 *
 * @param <O> immutable, target-specific output type
 */
@FunctionalInterface
public interface TargetOutputEvaluator<O> {

    /**
     * Evaluates the target's output for the supplied logical revision.
     *
     * @param context committed time, frozen inputs, and resolved playbacks for the step
     * @return immutable output for the target, or {@code null} to publish a
     *         {@linkplain OutputState.Cleared clear state}
     */
    O evaluate(TargetEvaluationContext context);
}

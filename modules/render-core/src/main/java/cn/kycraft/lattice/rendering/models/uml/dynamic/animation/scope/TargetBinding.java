package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Type-safe binding between one target endpoint, its output evaluator and its publication factory.
 *
 * <p>Register this binding with {@link ManagedAnimationScope.Builder#target(TargetBinding)}.
 * Its factory records the previous accepted output. Give each binding its own factory
 * to keep that history separate.
 *
 * @param <O> immutable, target-specific output type
 * @param target endpoint that receives publications and writes its render slot
 * @param evaluator computes the logical output, or returns {@code null} to publish a clear state
 * @param factory converts evaluated results into states using this binding's accepted history
 */
public record TargetBinding<O>(
        AnimationTarget<O> target,
        TargetOutputEvaluator<O> evaluator,
        TargetPublicationFactory<O> factory
) {

    /**
     * Creates a binding that retains the supplied endpoint, evaluator, and factory.
     *
     * @param target non-null endpoint owning the slot
     * @param evaluator non-null evaluator for that endpoint's output
     * @param factory non-null factory holding that binding's publication history
     */
    public TargetBinding {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(evaluator, "evaluator");
        Objects.requireNonNull(factory, "factory");
    }

    /**
     * Reads the endpoint's stable address for registration and publication routing.
     *
     * @return the address supplied by {@link AnimationTarget#ref()}
     */
    public AnimationTargetRef ref() {
        return target.ref();
    }
}

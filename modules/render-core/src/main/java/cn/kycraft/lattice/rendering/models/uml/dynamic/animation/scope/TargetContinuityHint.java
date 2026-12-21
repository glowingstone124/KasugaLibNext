package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import org.jetbrains.annotations.Nullable;

/**
 * Optional continuity selection carried by a target's logical output.
 *
 * <p>The {@link TargetPublicationFactory} selects {@link Continuity#SNAP} for a fresh history
 * or a seek. For other active outputs, a supplied mode takes precedence over the default based
 * on time delta. For example, an evaluator can request a snap when a clip crosses its loop seam.
 */
public interface TargetContinuityHint {

    /**
     * Supplies this output's stable sampling preference.
     *
     * @return continuity to use when there is prior output and the step is not a seek, or
     *         {@code null} to use the factory's default
     */
    @Nullable
    Continuity continuityHint();
}

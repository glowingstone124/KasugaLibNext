package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Sampling policy carried by an active target publication.
 *
 * <p>The policy describes how to use the previous and current logical outputs. The target
 * selects the blend appropriate to its output type when interpolation is requested.
 *
 * @see OutputState.Active#continuity()
 */
public enum Continuity {
    /**
     * Requests a blend between the previous and current outputs using the
     * {@linkplain RenderSampleContext#interpolationAlpha() frame interpolation fraction}.
     * A sample with only a current output can use it directly.
     */
    INTERPOLATE,

    /**
     * Uses the current output directly for the frame. The publication factory selects this
     * by default for a zero-delta step with an existing output history.
     */
    HOLD_CURRENT,

    /**
     * Selects the current output directly at a discontinuity, such as a seek or a loop seam.
     * The publication factory also selects this for the first active output in a fresh history.
     */
    SNAP
}

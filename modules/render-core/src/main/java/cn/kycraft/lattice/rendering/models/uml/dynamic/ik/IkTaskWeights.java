package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * Dimensionless weights for the position and orientation portions of an IK task.
 * Weights affect optimization; success uses the active residual tolerances.
 *
 * @param position weight of the enabled translation channels
 * @param orientation weight of the enabled rotation-log channels
 */
public record IkTaskWeights(
        float position,
        float orientation) {

    /**
     * Creates weights for the two channel groups. Zero disables a group.
     *
     * @throws IllegalArgumentException if either weight is negative or non-finite
     */
    public IkTaskWeights {
        if (!Float.isFinite(position) || position < 0f
                || !Float.isFinite(orientation) || orientation < 0f) {
            throw new IllegalArgumentException("task weights must be finite and non-negative");
        }
    }

    /**
     * Returns the defaults for the given target mode.
     *
     * @param mode the target mode
     * @return weights (1, 1) for pose targets and (1, 0) for other modes
     * @throws IllegalArgumentException if the mode is null
     */
    public static IkTaskWeights forMode(TargetMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("task weights mode must not be null");
        }
        return mode == TargetMode.POSE
                ? new IkTaskWeights(1f, 1f)
                : new IkTaskWeights(1f, 0f);
    }
}

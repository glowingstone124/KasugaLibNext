package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * Per-axis switches for an IK task. A channel participates when enabled
 * and the associated task weight is positive.
 *
 * @param px whether solver-space translation X participates
 * @param py whether solver-space translation Y participates
 * @param pz whether solver-space translation Z participates
 * @param rx whether the X component of the rotation-log error participates
 * @param ry whether the Y component of the rotation-log error participates
 * @param rz whether the Z component of the rotation-log error participates
 */
public record IkTaskMask(
        boolean px,
        boolean py,
        boolean pz,
        boolean rx,
        boolean ry,
        boolean rz) {

    /**
     * Returns the defaults for the given target mode.
     *
     * @param mode the target mode
     * @return all six channels for pose targets, or translation channels for other modes
     * @throws IllegalArgumentException if the mode is null
     */
    public static IkTaskMask forMode(TargetMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("task mask mode must not be null");
        }
        return mode == TargetMode.POSE
                ? new IkTaskMask(true, true, true, true, true, true)
                : new IkTaskMask(true, true, true, false, false, false);
    }
}

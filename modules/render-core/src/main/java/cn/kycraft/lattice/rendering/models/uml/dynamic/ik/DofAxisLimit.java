package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * Authorization and bounds for one joint-frame axis. Rotation bounds use
 * radians and translation bounds use blocks.
 *
 * @param state whether the solver may vary the axis and whether bounds apply
 * @param min inclusive lower bound for a limited axis, or zero otherwise
 * @param max inclusive upper bound for a limited axis, or zero otherwise
 */
public record DofAxisLimit(DofState state, float min, float max) {
    /**
     * Creates an axis constraint with finite bounds. A limited interval
     * contains zero and has a lower bound strictly below its upper bound.
     * Free and locked states use zero for both stored bounds.
     *
     * @throws IllegalArgumentException if the state or bounds are invalid
     */
    public DofAxisLimit {
        if (state == null) {
            throw new IllegalArgumentException("DOF state must not be null");
        }
        if (!Float.isFinite(min) || !Float.isFinite(max)) {
            throw new IllegalArgumentException("DOF bounds must be finite");
        }
        if (state == DofState.LIMITED) {
            if (min > 0f || max < 0f || min >= max) {
                throw new IllegalArgumentException("LIMITED bounds must contain zero and satisfy min < max");
            }
        } else if (min != 0f || max != 0f) {
            throw new IllegalArgumentException("only LIMITED permits bounds; FREE/LOCKED require canonical zero bounds");
        }
    }
}

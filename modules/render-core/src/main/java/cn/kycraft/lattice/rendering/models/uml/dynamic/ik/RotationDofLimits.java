package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.Objects;

/**
 * Limits for the three joint-frame rotation axes.
 *
 * @param x X-axis constraint in radians
 * @param y Y-axis constraint in radians
 * @param z Z-axis constraint in radians
 */
public record RotationDofLimits(DofAxisLimit x, DofAxisLimit y, DofAxisLimit z) {
    /**
     * Creates a complete set of limits for the joint frame.
     *
     * @throws NullPointerException if an axis constraint is null
     * @throws IllegalArgumentException if a bound is outside the inclusive range −π to π
     */
    public RotationDofLimits {
        for (DofAxisLimit limit : new DofAxisLimit[] { x, y, z }) {
            Objects.requireNonNull(limit, "rotation requires x, y and z");
            if (limit.min() < -(float) Math.PI || limit.max() > (float) Math.PI) {
                throw new IllegalArgumentException("rotation DOF bounds must be within [-pi, pi]");
            }
        }
    }

    /**
     * Looks up a constraint by axis index.
     *
     * @param index 0 for X, 1 for Y, or 2 for Z
     * @return the selected axis constraint
     * @throws IndexOutOfBoundsException if the index is outside 0 through 2
     */
    public DofAxisLimit axis(int index) {
        return switch (index) {
            case 0 -> x;
            case 1 -> y;
            case 2 -> z;
            default -> throw new IndexOutOfBoundsException(index);
        };
    }
}

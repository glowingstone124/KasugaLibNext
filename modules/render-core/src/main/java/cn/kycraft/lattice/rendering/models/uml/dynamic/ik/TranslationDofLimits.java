package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.Objects;

/**
 * Limits for the three joint-frame translation axes.
 *
 * @param x X-axis constraint in blocks
 * @param y Y-axis constraint in blocks
 * @param z Z-axis constraint in blocks
 */
public record TranslationDofLimits(DofAxisLimit x, DofAxisLimit y, DofAxisLimit z) {
    /**
     * Creates a complete set of limits for the joint frame.
     *
     * @throws NullPointerException if an axis constraint is null
     */
    public TranslationDofLimits {
        Objects.requireNonNull(x, "translation.x");
        Objects.requireNonNull(y, "translation.y");
        Objects.requireNonNull(z, "translation.z");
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

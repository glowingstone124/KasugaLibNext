package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

/**
 * Describes an interactive drag profile. At drag creation the Box3D backend uses
 * {@link #biasRate()} as the native joint frequency and a fixed damping ratio of
 * two. The other components are retained as profile metadata. Changing the
 * world's profile selects settings for subsequent drags.
 *
 * @param positionSlop retained positional tolerance
 * @param positionStiffness retained position stiffness coefficient
 * @param maxPositionCorrection retained positional correction cap
 * @param biasRate frequency in hertz passed to a newly created Box3D drag joint
 * @param maxBiasSpeed retained bias-speed cap
 * @param maxTargetSpeed retained target-speed cap
 * @param maxVelocityImpulse retained velocity-impulse cap
 * @param relativeLinearDamping retained relative linear damping coefficient
 * @param relativeAngularDamping retained relative angular damping coefficient
 */
public record DragSettings(float positionSlop, float positionStiffness,
                           float maxPositionCorrection, float biasRate,
                           float maxBiasSpeed, float maxTargetSpeed,
                           float maxVelocityImpulse, float relativeLinearDamping,
                           float relativeAngularDamping) {
    /**
     * Initial world profile; new drag joints use a 7 Hz native constraint.
     */
    public static final DragSettings DEFAULT = new DragSettings(
            0.002f, 0.16f, 0.012f, 7f, 4f, 6f, 0.65f, 12.643f, 4.899f);

    /**
     * Stores nine finite, nonnegative drag parameters; zero is accepted for each component.
     *
     * @param positionSlop retained positional tolerance
     * @param positionStiffness retained position stiffness coefficient
     * @param maxPositionCorrection retained positional correction cap
     * @param biasRate frequency in hertz passed to a newly created Box3D drag joint
     * @param maxBiasSpeed retained bias-speed cap
     * @param maxTargetSpeed retained target-speed cap
     * @param maxVelocityImpulse retained velocity-impulse cap
     * @param relativeLinearDamping retained relative linear damping coefficient
     * @param relativeAngularDamping retained relative angular damping coefficient
     * @throws IllegalArgumentException if any component is negative, infinite or NaN
     */
    public DragSettings {
        if (!finiteNonNegative(positionSlop) || !finiteNonNegative(positionStiffness)
                || !finiteNonNegative(maxPositionCorrection) || !finiteNonNegative(biasRate)
                || !finiteNonNegative(maxBiasSpeed) || !finiteNonNegative(maxTargetSpeed)
                || !finiteNonNegative(maxVelocityImpulse)
                || !finiteNonNegative(relativeLinearDamping)
                || !finiteNonNegative(relativeAngularDamping)) {
            throw new IllegalArgumentException("drag settings must be finite and non-negative");
        }
    }

    private static boolean finiteNonNegative(float value) {
        return Float.isFinite(value) && value >= 0f;
    }
}

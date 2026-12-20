package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * Configures rotation and translation independently along the joint frame's X, Y and Z axes.
 *
 * @param rotation rotation limits in radians, or {@code null} to leave all rotation axes inactive
 * @param translation translation limits in blocks, or {@code null} to leave all translation axes inactive
 */
public record JointDofLimits(RotationDofLimits rotation, TranslationDofLimits translation) {
    /**
     * Creates the channel configuration. At least one channel is required; a present channel may
     * explicitly lock all of its axes.
     *
     * @param rotation rotation limits, or {@code null}
     * @param translation translation limits, or {@code null}
     * @throws IllegalArgumentException if both channels are absent
     */
    public JointDofLimits {
        if (rotation == null && translation == null) {
            throw new IllegalArgumentException("dof requires rotation or translation");
        }
    }
}

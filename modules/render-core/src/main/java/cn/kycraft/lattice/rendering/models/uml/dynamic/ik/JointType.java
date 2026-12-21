package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * Selects the preset fields and default reference for a {@link JointDefinition}.
 * Explicit {@link JointDofLimits} supply the active rotation and translation axes when present.
 */
public enum JointType {
    /** Free rotation about the three joint-frame axes. */
    FREE_ROTATION,
    /** Fixed joint with no active variables in the preset layout. */
    FIXED,
    /** Legacy joint with paired X/Y/Z Euler bounds in radians. */
    LEGACY_EULER,
    /** Legacy hinge with scalar angle bounds in radians and optional paired Euler bounds. */
    LEGACY_HINGE,
    /** Legacy rotor with a cone angle and optional paired Euler and twist bounds. */
    LEGACY_ROTOR,
    /** Rotation about a hinge axis with scalar angle bounds in radians. */
    HINGE,
    /** Cone-limited rotation around a reference axis. */
    ROTOR,
    /** Cone-limited swing around a reference axis with optional paired twist bounds. */
    SWING_TWIST,
    /** Translation along a joint-frame axis with displacement bounds in blocks. */
    PRISMATIC
}

package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.Frames.Pose;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.Objects;

/**
 * Java-side description of a Box3D spherical joint. Constraint solving is
 * performed exclusively by Box3D.
 */
public class BallJoint {
    /**
     * First body, retained by identity as the reference side of the joint.
     */
    protected final SimBody bodyA;
    /**
     * Second body, retained by identity as the measured side of the joint.
     */
    protected final SimBody bodyB;
    /**
     * Owned mutable attachment frame in the first body's coordinates.
     */
    protected final Pose localA;
    /**
     * Owned mutable attachment frame in the second body's coordinates.
     */
    protected final Pose localB;
    private final Vector3f positionMin;
    private final Vector3f positionMax;
    private final Vector3f rotationMinimum;
    private final Vector3f rotationMaximum;
    private final Vector3f springLinear;
    private final Vector3f springAngular;
    private final RotationLimiter rotationLimiter;
    private final Vector3f twistAxis;

    /**
     * Describes a spherical connection between two bodies. The joint retains the bodies
     * and optional limiter by reference, copies its local frames and vectors, and
     * normalizes the supplied twist direction. Registration with a world is a separate step.
     *
     * @param bodyA first body, whose joint frame is the reference for relative measurements
     * @param bodyB second body, whose joint frame is measured relative to the first
     * @param localA joint frame expressed in body A's coordinates; copied
     * @param localB joint frame expressed in body B's coordinates; copied
     * @param positionMin authored lower linear bounds retained as metadata
     * @param positionMax authored upper linear bounds retained as metadata
     * @param rotationMinimum lower per-axis Euler limits in radians
     * @param rotationMaximum upper per-axis Euler limits in radians
     * @param springLinear authored linear spring parameters retained as metadata
     * @param springAngular authored angular spring parameters retained as metadata
     * @param rotationLimiter optional rotation profile; use {@code null} for component bounds
     * @param twistAxis nonzero joint-local direction about which twist is measured
     * @throws NullPointerException if a body, frame or vector argument is null
     */
    public BallJoint(SimBody bodyA, SimBody bodyB, Pose localA, Pose localB,
                     Vector3f positionMin, Vector3f positionMax,
                     Vector3f rotationMinimum, Vector3f rotationMaximum,
                     Vector3f springLinear, Vector3f springAngular,
                     RotationLimiter rotationLimiter, Vector3f twistAxis) {
        this.bodyA = Objects.requireNonNull(bodyA, "bodyA");
        this.bodyB = Objects.requireNonNull(bodyB, "bodyB");
        this.localA = new Pose(localA.position, localA.rotation);
        this.localB = new Pose(localB.position, localB.rotation);
        this.positionMin = new Vector3f(positionMin);
        this.positionMax = new Vector3f(positionMax);
        this.rotationMinimum = new Vector3f(rotationMinimum);
        this.rotationMaximum = new Vector3f(rotationMaximum);
        this.springLinear = new Vector3f(springLinear);
        this.springAngular = new Vector3f(springAngular);
        this.rotationLimiter = rotationLimiter;
        this.twistAxis = new Vector3f(twistAxis).normalize();
    }

    /** Authored-limit metadata used by the Box3D adapter and diagnostics. */
    public interface RotationLimiter {
        /**
         * Projects a relative orientation into this profile's permitted range.
         *
         * @param relativeRotation orientation of the second joint frame relative to the first
         * @param twistAxis joint-local twist direction
         * @return the orientation selected by the limiter
         */
        Quaternionf clamp(Quaternionf relativeRotation, Vector3f twistAxis);
        /**
         * Measures how far a relative orientation lies beyond the angular profile.
         *
         * @param relativeRotation orientation of the second joint frame relative to the first
         * @param twistAxis joint-local twist direction
         * @return angular excess in radians, zero for an allowed orientation
         */
        float violation(Quaternionf relativeRotation, Vector3f twistAxis);
        /**
         * Returns the profile coefficient used for friction when both bodies use profiled ragdoll dynamics.
         *
         * @return profile stiffness coefficient; a nonpositive value leaves this tuning inactive
         */
        float stiffness();
        /**
         * Supplies the swing-cone angle used when constructing the native spherical joint.
         *
         * @return cone angle in radians, or {@code NaN} to derive limits from the authored Euler bounds
         */
        default float box3dConeAngle() { return Float.NaN; }
        /**
         * Supplies the lower native twist limit when a finite cone override is present.
         *
         * @return lower twist angle in radians; the default is {@code NaN}
         */
        default float box3dLowerTwistAngle() { return Float.NaN; }
        /**
         * Supplies the upper native twist limit when a finite cone override is present.
         *
         * @return upper twist angle in radians; the default is {@code NaN}
         */
        default float box3dUpperTwistAngle() { return Float.NaN; }
    }

    /**
     * Identifies the reference body.
     *
     * @return the retained first body
     */
    public SimBody bodyA() { return bodyA; }
    /**
     * Identifies the second body.
     *
     * @return the retained second body
     */
    public SimBody bodyB() { return bodyB; }
    /**
     * Reads the reference attachment frame.
     *
     * @return a copy of the attachment frame in body A's coordinates
     */
    public Pose localFrameA() { return new Pose(localA.position, localA.rotation); }
    /**
     * Reads the second attachment frame.
     *
     * @return a copy of the attachment frame in body B's coordinates
     */
    public Pose localFrameB() { return new Pose(localB.position, localB.rotation); }
    /**
     * Reads the lower authored linear-limit metadata.
     *
     * @return a copy of the authored lower linear bounds
     */
    public Vector3f positionMinimum() { return new Vector3f(positionMin); }
    /**
     * Reads the upper authored linear-limit metadata.
     *
     * @return a copy of the authored upper linear bounds
     */
    public Vector3f positionMaximum() { return new Vector3f(positionMax); }
    /**
     * Reads the lower angular-limit metadata.
     *
     * @return a copy of the authored lower XYZ Euler bounds in radians
     */
    public Vector3f rotationMinimum() { return new Vector3f(rotationMinimum); }
    /**
     * Reads the upper angular-limit metadata.
     *
     * @return a copy of the authored upper XYZ Euler bounds in radians
     */
    public Vector3f rotationMaximum() { return new Vector3f(rotationMaximum); }
    /**
     * Reads the authored linear spring metadata.
     *
     * @return a copy of the authored linear spring coefficients
     */
    public Vector3f linearSpring() { return new Vector3f(springLinear); }
    /**
     * Reads the authored angular spring metadata.
     *
     * @return a copy of the authored angular spring coefficients
     */
    public Vector3f angularSpring() { return new Vector3f(springAngular); }
    /**
     * Reads the joint axis used to resolve twist.
     *
     * @return a copy of the normalized joint-local twist direction
     */
    public Vector3f twistAxis() { return new Vector3f(twistAxis); }
    /**
     * Reads the optional rotation profile.
     *
     * @return the retained limit profile, or {@code null} for component bounds
     */
    public RotationLimiter rotationLimiter() { return rotationLimiter; }

    /**
     * Composes each body pose with its local attachment, then measures the second joint origin in the first joint frame.
     *
     * @return a new vector giving the current relative translation
     */
    public Vector3f relativePosition() {
        return Frames.relative(frameOf(bodyA, localA), frameOf(bodyB, localB)).position;
    }

    /**
     * Measures the orientation of the second joint frame in the first using the current poses of both bodies.
     *
     * @return a new vector of wrapped XYZ Euler angles, in radians
     */
    public Vector3f relativeRotation() {
        return Frames.euler(Frames.relative(frameOf(bodyA, localA), frameOf(bodyB, localB)).rotation);
    }

    /**
     * Measures the current departure from the angular bounds. A profile receives a normalized relative quaternion with nonnegative scalar component. Without a profile, each XYZ angle is compared with its two bounds in sorted order.
     *
     * @return the profile excess floored at zero, or the largest positive component excess in radians
     */
    public float angularLimitViolation() {
        Quaternionf rotation = Frames.relative(frameOf(bodyA, localA), frameOf(bodyB, localB)).rotation;
        if (rotationLimiter != null) {
            return Math.max(0f, rotationLimiter.violation(canonical(rotation), twistAxis));
        }
        Vector3f angles = Frames.euler(rotation);
        return Math.max(
                Math.max(limitViolation(angles.x, rotationMinimum.x, rotationMaximum.x),
                        limitViolation(angles.y, rotationMinimum.y, rotationMaximum.y)),
                limitViolation(angles.z, rotationMinimum.z, rotationMaximum.z));
    }

    private static Pose frameOf(SimBody body, Pose local) {
        return Frames.compose(new Pose(body.positionRef(), body.rotationRef()), local);
    }

    private static float limitViolation(float value, float first, float second) {
        float minimum = Math.min(first, second);
        float maximum = Math.max(first, second);
        return Math.max(0f, Math.max(minimum - value, value - maximum));
    }

    private static Quaternionf canonical(Quaternionf rotation) {
        Quaternionf result = new Quaternionf(rotation).normalize();
        return result.w < 0f ? result.mul(-1f) : result;
    }
}

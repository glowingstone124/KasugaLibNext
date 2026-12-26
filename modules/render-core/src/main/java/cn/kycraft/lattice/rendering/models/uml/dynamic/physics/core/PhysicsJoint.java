package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.Frames.Pose;
import org.joml.Quaternionf;

import java.util.Objects;

/**
 * Base type for generic Box3D joints managed through {@link RigidBodyWorld}:
 * weld, distance, revolute and prismatic. Constraint solving happens
 * exclusively inside native Box3D; subclasses only carry authored settings
 * and forward live tuning calls to their bound native handle.
 */
public abstract sealed class PhysicsJoint
        permits WeldJoint, DistanceJoint, RevoluteJoint, PrismaticJoint {
    private final SimBody bodyA;
    private final SimBody bodyB;
    private final Pose localA;
    private final Pose localB;
    /** Positive constraint solver frequency override; zero keeps the engine default. */
    private final float constraintHertz;
    private final float constraintDampingRatio;
    private final boolean collideConnected;
    /** Packed native handle, written by the owning backend. Zero while unbound. */
    long nativeId;

    /**
     * Captures the two bodies and copies their attachment frames. Positive finite solver
     * overrides are retained; other values select the native default for that setting.
     *
     * @param bodyA first body, whose joint frame is the reference for relative measurements
     * @param bodyB second body, whose joint frame is measured relative to the first
     * @param localA joint frame expressed in body A's coordinates; copied
     * @param localB joint frame expressed in body B's coordinates; copied
     * @param constraintHertz native constraint frequency override, in hertz
     * @param constraintDampingRatio native constraint damping-ratio override
     * @param collideConnected whether the two connected bodies may collide
     * @throws NullPointerException if either body or frame is null
     */
    protected PhysicsJoint(SimBody bodyA, SimBody bodyB,
                           Pose localA, Pose localB,
                           float constraintHertz, float constraintDampingRatio,
                           boolean collideConnected) {
        this.bodyA = Objects.requireNonNull(bodyA, "bodyA");
        this.bodyB = Objects.requireNonNull(bodyB, "bodyB");
        this.localA = new Pose(localA.position, localA.rotation);
        this.localB = new Pose(localB.position, localB.rotation);
        this.constraintHertz = clampPositive(constraintHertz);
        this.constraintDampingRatio = clampPositive(constraintDampingRatio);
        this.collideConnected = collideConnected;
    }

    /**
     * Identifies the first endpoint.
     *
     * @return the retained first body
     */
    public final SimBody bodyA() { return bodyA; }
    /**
     * Identifies the second endpoint.
     *
     * @return the retained second body
     */
    public final SimBody bodyB() { return bodyB; }
    /**
     * Reads the first attachment.
     *
     * @return a copy of the attachment frame in body A's coordinates
     */
    public final Pose localFrameA() { return new Pose(localA.position, localA.rotation); }
    /**
     * Reads the second attachment.
     *
     * @return a copy of the attachment frame in body B's coordinates
     */
    public final Pose localFrameB() { return new Pose(localB.position, localB.rotation); }
    /**
     * Reads the normalized frequency override.
     *
     * @return the constraint frequency in hertz, or zero to use the native default
     */
    public final float constraintHertz() { return constraintHertz; }
    /**
     * Reads the normalized damping override.
     *
     * @return the constraint damping ratio, or zero to use the native default
     */
    public final float constraintDampingRatio() { return constraintDampingRatio; }
    /**
     * Reads the collision flag passed to the native joint.
     *
     * @return whether its two connected bodies are allowed to collide
     */
    public final boolean collideConnected() { return collideConnected; }

    /**
     * Reads the binding flag recorded by this object. Explicit removal from the world clears it; closing the world itself does not clear this stored flag.
     *
     * @return whether a nonzero native handle is recorded
     */
    public final boolean isBound() { return nativeId != 0L; }

    /**
     * Normalizes a solver override before passing it to the backend.
     *
     * @param value candidate override
     * @return the value if finite and positive, otherwise zero
     */
    protected static float clampPositive(float value) {
        return Float.isFinite(value) && value > 0f ? value : 0f;
    }

    /**
     * Creates a mutable identity orientation for an attachment frame.
     *
     * @return a new identity quaternion
     */
    protected static Quaternionf identity() {
        return new Quaternionf();
    }
}

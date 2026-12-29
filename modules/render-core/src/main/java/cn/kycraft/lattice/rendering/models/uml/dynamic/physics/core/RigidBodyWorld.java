package cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core;

import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.Frames.Pose;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Java ownership and fixed-step adapter for the native Box3D world.
 *
 * <p>Box3D integrates bodies, detects collisions and solves constraints. The Java
 * body instances mirror its state. Positions passed to Box3D are relative to
 * {@link #worldOrigin()}; force and impulse directions use the simulation axes.</p>
 *
 * <p>Serialize access to a world, including stepping, queries and registration.
 * Its body mirrors and native query buffers are shared. For a continuous force,
 * use {@link KinematicDriver#beginStep(RigidBodyWorld)} to submit it once per
 * fixed step. Close the world when its native resources are no longer needed.</p>
 */
public final class RigidBodyWorld implements AutoCloseable {
    private static final float EARTH_GRAVITY = 9.80665f;
    private static final float DEFAULT_SIMULATION_HERTZ = 120f;
    private static final int DEFAULT_MAX_FIXED_STEPS_PER_UPDATE = 12;
    private static final float DEFAULT_CONSTRAINT_HERTZ = 60f;
    private static final float DEFAULT_CONSTRAINT_DAMPING_RATIO = 2f;
    private static final float DEFAULT_MAX_LINEAR_SPEED = 100f;
    private static final float DEFAULT_MAX_ANGULAR_SPEED = 50f;

    /** Native subdivisions per fixed step suggested for a general-purpose world. */
    public static final int DEFAULT_SUBSTEP_COUNT = 4;
    /** Native subdivisions per fixed step suggested for a profiled ragdoll. */
    public static final int PROFILE_SUBSTEP_COUNT = 4;

    /** Supplies per-step control and target poses to the running world. */
    public interface KinematicDriver {
        /**
         * Runs once before each fixed step. Forces queued here apply to that
         * step; a single world update may execute multiple fixed steps.
         *
         * @param world world being stepped
         */
        void beginStep(RigidBodyWorld world);
        /**
         * Supplies the requested pose for an enabled kinematic body.
         *
         * @param body kinematic body whose target is being evaluated
         * @return non-null target position and rotation in simulation-local coordinates
         */
        Pose kinematicTarget(SimBody body);

        /**
         * Leaves kinematic bodies at their current poses.
         *
         * @return driver that performs no per-step work and uses each kinematic body's current pose as its target
         */
        static KinematicDriver none() {
            return new KinematicDriver() {
                @Override public void beginStep(RigidBodyWorld world) {}
                @Override public Pose kinematicTarget(SimBody body) {
                    return new Pose(body.positionRef(), body.rotationRef());
                }
            };
        }
    }

    private final List<SimBody> bodies = new ArrayList<>();
    private final List<BallJoint> joints = new ArrayList<>();
    private final List<PhysicsJoint> physicsJoints = new ArrayList<>();
    private final Box3DBackend backend;
    private final Vector3f gravity = new Vector3f(0f, -EARTH_GRAVITY, 0f);
    private final Vector3d worldOrigin = new Vector3d();

    private int solverIterations = 1;
    private float simulationHertz = DEFAULT_SIMULATION_HERTZ;
    private int substepCount;
    private float constraintHertz = DEFAULT_CONSTRAINT_HERTZ;
    private float constraintDampingRatio = DEFAULT_CONSTRAINT_DAMPING_RATIO;
    private float maxLinearSpeed = DEFAULT_MAX_LINEAR_SPEED;
    private float maxAngularSpeed = DEFAULT_MAX_ANGULAR_SPEED;
    private int maxFixedStepsPerUpdate = DEFAULT_MAX_FIXED_STEPS_PER_UPDATE;
    private float accumulatedTime;
    private int lastFixedStepCount;
    private float droppedSimulationTime;
    private boolean sleepingEnabled = true;
    private boolean continuousCollisionEnabled = true;
    private boolean collisionsEnabled = true;
    private boolean selfCollisionsEnabled = true;
    private float restitutionThreshold = 1f;
    private boolean sleeping;
    private float sleepTime;
    private CollisionEnvironment collisionEnvironment;
    private DragSettings dragSettings = DragSettings.DEFAULT;
    private SimBody draggedBody;
    private boolean closed;

    /**
     * Creates a world and registers the initial bodies and ball joints. The
     * lists are copied; their objects serve as the world's registration handles.
     *
     * @param bodies bodies to register before creating joints
     * @param joints initial ball joints whose endpoints are in {@code bodies}
     * @param substepCount native subdivisions per fixed step, from 1 through 50
     * @throws NullPointerException if either list is null
     * @throws IllegalArgumentException if the substep count is out of range, a body supplies an empty shape list,
     *                                  or a joint endpoint is not registered
     * @throws IllegalStateException if the native library is unavailable, or Box3D cannot create a world, body, shape or joint
     */
    public RigidBodyWorld(List<? extends SimBody> bodies,
                          List<? extends BallJoint> joints,
                          int substepCount) {
        if (substepCount < 1 || substepCount > 50) {
            throw new IllegalArgumentException("substepCount must be within [1, 50]");
        }
        this.substepCount = substepCount;
        this.bodies.addAll(Objects.requireNonNull(bodies, "bodies"));
        this.joints.addAll(Objects.requireNonNull(joints, "joints"));
        backend = new Box3DBackend(gravity, sleepingEnabled, continuousCollisionEnabled);
        try {
            backend.setRestitutionThreshold(restitutionThreshold);
            backend.setMaximumLinearSpeed(maxLinearSpeed);
            for (SimBody body : this.bodies) backend.addBody(body);
            for (BallJoint joint : this.joints) backend.addJoint(joint);
        } catch (RuntimeException | Error failure) {
            backend.close();
            throw failure;
        }
    }

    /**
     * Registers a body in this simulation unless it is already present.
     *
     * @param body body to register
     * @return true if the body was added, false if it was already registered
     * @throws NullPointerException if {@code body} is null
     * @throws IllegalStateException if the world is closed
     */
    public boolean add(SimBody body) {
        ensureOpen();
        Objects.requireNonNull(body, "body");
        if (bodies.contains(body)) return false;
        backend.addBody(body);
        bodies.add(body);
        return true;
    }

    /**
     * Unregisters a body and its attached joints. Ends an active drag on that
     * body before removing its native handle.
     *
     * @param body body to unregister
     * @return true if the body was removed, false if it was not registered
     * @throws NullPointerException if {@code body} is null
     * @throws IllegalStateException if the world is closed
     */
    public boolean remove(SimBody body) {
        ensureOpen();
        if (!bodies.remove(Objects.requireNonNull(body, "body"))) return false;
        if (draggedBody == body) endDrag();
        List<BallJoint> attachedJoints = joints.stream()
                .filter(joint -> joint.bodyA() == body || joint.bodyB() == body)
                .toList();
        for (BallJoint joint : attachedJoints) remove(joint);
        List<PhysicsJoint> attachedPhysicsJoints = physicsJoints.stream()
                .filter(joint -> joint.bodyA() == body || joint.bodyB() == body)
                .toList();
        for (PhysicsJoint joint : attachedPhysicsJoints) remove(joint);
        backend.removeBody(body);
        return true;
    }

    /**
     * Registers a ball joint between two bodies already in this world.
     *
     * @param joint ball joint to register; supply each joint only once
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalArgumentException if either endpoint is not registered
     * @throws IllegalStateException if the world is closed
     */
    public void add(BallJoint joint) {
        ensureOpen();
        BallJoint value = Objects.requireNonNull(joint, "joint");
        if (!bodies.contains(value.bodyA()) || !bodies.contains(value.bodyB())) {
            throw new IllegalArgumentException("joint bodies must belong to this world");
        }
        backend.addJoint(value);
        joints.add(value);
    }

    /**
     * Unregisters the joint without removing its bodies. If the joint is
     * absent, nothing changes.
     *
     * @param joint joint to remove
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalStateException if the world is closed
     */
    public void remove(BallJoint joint) {
        ensureOpen();
        BallJoint value = Objects.requireNonNull(joint, "joint");
        if (joints.remove(value)) backend.removeJoint(value);
    }

    /**
     * Registers a weld, distance, revolute or prismatic joint. An already
     * registered joint is ignored.
     *
     * @param joint joint whose two endpoints are registered bodies
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalArgumentException if either endpoint is not registered
     * @throws IllegalStateException if the world is closed
     */
    public void add(PhysicsJoint joint) {
        ensureOpen();
        PhysicsJoint value = Objects.requireNonNull(joint, "joint");
        if (physicsJoints.contains(value)) return;
        if (!bodies.contains(value.bodyA()) || !bodies.contains(value.bodyB())) {
            throw new IllegalArgumentException("joint bodies must belong to this world");
        }
        backend.addJoint(value);
        physicsJoints.add(value);
    }

    /**
     * Unregisters the joint without removing its bodies. If the joint is
     * absent, nothing changes.
     *
     * @param joint joint to remove
     * @throws NullPointerException if {@code joint} is null
     * @throws IllegalStateException if the world is closed
     */
    public void remove(PhysicsJoint joint) {
        ensureOpen();
        PhysicsJoint value = Objects.requireNonNull(joint, "joint");
        if (physicsJoints.remove(value)) backend.removeJoint(value);
    }

    /**
     * Lists the bodies in registration order.
     *
     * @return an unmodifiable live view, including disabled bodies
     */
    public List<SimBody> bodies() { return Collections.unmodifiableList(bodies); }
    /**
     * Lists the registered ball joints.
     *
     * @return an unmodifiable live view in registration order
     */
    public List<BallJoint> joints() { return Collections.unmodifiableList(joints); }
    /**
     * Lists the registered weld, distance, revolute and prismatic joints.
     *
     * @return an unmodifiable live view in registration order
     */
    public List<PhysicsJoint> physicsJoints() { return Collections.unmodifiableList(physicsJoints); }

    /**
     * Reads the host-world anchor used for coordinate conversion.
     *
     * @return an independent double-precision copy
     */
    public Vector3d worldOrigin() { return new Vector3d(worldOrigin); }

    /**
     * Sets the anchor used for coordinate conversion without moving existing
     * native bodies in simulation-local space.
     *
     * @param origin new finite host-world anchor, copied on assignment
     * @throws NullPointerException if {@code origin} is null
     * @throws IllegalArgumentException if any component is non-finite
     */
    public void setWorldOrigin(Vector3dc origin) {
        Objects.requireNonNull(origin, "origin");
        if (!Double.isFinite(origin.x()) || !Double.isFinite(origin.y()) || !Double.isFinite(origin.z())) {
            throw new IllegalArgumentException("world origin must be finite");
        }
        worldOrigin.set(origin);
    }

    /**
     * Subtracts the world anchor in double precision before converting to floats.
     *
     * @param x host-world X coordinate
     * @param y host-world Y coordinate
     * @param z host-world Z coordinate
     * @return new simulation-local position
     */
    public Vector3f worldToLocal(double x, double y, double z) {
        return new Vector3f((float) (x - worldOrigin.x),
                (float) (y - worldOrigin.y), (float) (z - worldOrigin.z));
    }

    /**
     * Adds the world anchor to a simulation-local point.
     *
     * @param local point relative to the world anchor
     * @return new double-precision host-world position
     * @throws NullPointerException if {@code local} is null
     */
    public Vector3d localToWorld(Vector3f local) {
        Objects.requireNonNull(local, "local");
        return new Vector3d(worldOrigin).add(local.x, local.y, local.z);
    }

    /**
     * Applies an instantaneous linear impulse at the center of mass and refreshes the Java body state.
     *
     * @param body enabled body registered here with positive inverse linear mass
     * @param impulse change in linear momentum in simulation axes
     * @return true if submitted to Box3D; false for a missing, disabled or non-dynamic body or a non-finite or null vector
     */
    public boolean applyImpulse(SimBody body, Vector3f impulse) {
        if (!ownsDynamicBody(body) || impulse == null || !impulse.isFinite()) return false;
        return backend.applyImpulse(body, impulse, null);
    }

    /**
     * Applies a linear impulse at a point and refreshes the Java body state.
     * An off-center impulse can also change angular velocity.
     *
     * @param body enabled body registered here with positive inverse linear mass
     * @param impulse change in linear momentum in simulation axes
     * @param worldPoint point of application relative to the world anchor, not relative to the body
     * @return true if submitted to Box3D; false for a missing, disabled or non-dynamic body or a non-finite or null vector
     */
    public boolean applyImpulse(SimBody body, Vector3f impulse, Vector3f worldPoint) {
        if (!ownsDynamicBody(body) || impulse == null || !impulse.isFinite()
                || worldPoint == null || !worldPoint.isFinite()) return false;
        return backend.applyImpulse(body, impulse, worldPoint);
    }

    /**
     * Applies an instantaneous change in angular momentum and refreshes the Java body state.
     *
     * @param body enabled body registered here with positive inverse linear mass
     * @param impulse angular impulse about the simulation axes
     * @return true if submitted to Box3D; false for a missing, disabled or non-dynamic body or a non-finite or null vector
     */
    public boolean applyAngularImpulse(SimBody body, Vector3f impulse) {
        return ownsDynamicBody(body) && impulse != null && impulse.isFinite()
                && backend.applyAngularImpulse(body, impulse);
    }

    /**
     * Adds a force at the center of mass for the next fixed step. Submit it in
     * {@link KinematicDriver#beginStep(RigidBodyWorld)} to sustain it across several steps.
     *
     * @param body enabled body registered here with positive inverse linear mass
     * @param force force in simulation axes
     * @return true if submitted to Box3D; false for a missing, disabled or non-dynamic body or a non-finite or null vector
     */
    public boolean applyForce(SimBody body, Vector3f force) {
        return ownsDynamicBody(body) && force != null && force.isFinite()
                && backend.applyForce(body, force, null);
    }

    /**
     * Adds a force for the next fixed step at the given point, including its moment about the center of mass.
     *
     * @param body enabled body registered here with positive inverse linear mass
     * @param force force in simulation axes
     * @param worldPoint point of application relative to the world anchor, not relative to the body
     * @return true if submitted to Box3D; false for a missing, disabled or non-dynamic body or a non-finite or null vector
     */
    public boolean applyForce(SimBody body, Vector3f force, Vector3f worldPoint) {
        return ownsDynamicBody(body) && force != null && force.isFinite()
                && worldPoint != null && worldPoint.isFinite()
                && backend.applyForce(body, force, worldPoint);
    }

    /**
     * Adds torque for the next fixed step. Submit it once per fixed step for a sustained effect.
     *
     * @param body enabled body registered here with positive inverse linear mass
     * @param torque torque about the simulation axes
     * @return true if submitted to Box3D; false for a missing, disabled or non-dynamic body or a non-finite or null vector
     */
    public boolean applyTorque(SimBody body, Vector3f torque) {
        return ownsDynamicBody(body) && torque != null && torque.isFinite()
                && backend.applyTorque(body, torque);
    }

    /**
     * Changes one body's multiplier for the world gravity vector.
     *
     * @param body enabled body registered here with positive inverse linear mass
     * @param scale finite dimensionless multiplier; zero cancels gravity, a negative value reverses it
     * @return true if submitted to Box3D, false if the body is ineligible or the scale is not finite
     */
    public boolean setGravityScale(SimBody body, float scale) {
        return ownsDynamicBody(body) && Float.isFinite(scale)
                && backend.setGravityScale(body, scale);
    }

    /**
     * Reads the multiplier from the registered native body, including when it is disabled.
     *
     * @param body body whose gravity multiplier to look up
     * @return the current multiplier, or {@link Float#NaN} if the body is null or has no registered native handle
     */
    public float gravityScale(SimBody body) {
        return body != null && bodies.contains(body) ? backend.gravityScale(body) : Float.NaN;
    }

    /**
     * Requests a change to one body's native sleep state.
     *
     * @param body enabled body registered here with positive inverse linear mass
     * @param awake true to wake the body, false to put it to sleep
     * @return true if submitted to Box3D, false if the body is absent, disabled or non-dynamic
     */
    public boolean setAwake(SimBody body, boolean awake) {
        return ownsDynamicBody(body) && backend.setAwake(body, awake);
    }

    /**
     * Queries the body's current native wake state, independently of the step summary in {@link #sleeping()}.
     *
     * @param body body whose native state to inspect
     * @return true for a registered, enabled body that Box3D reports awake
     */
    public boolean awake(SimBody body) {
        return body != null && bodies.contains(body) && backend.awake(body);
    }

    /**
     * Toggles native participation while retaining the registered body and its joints.
     * An already-applied setting succeeds.
     *
     * @param body registered body to enable or disable
     * @param enabled true to simulate the body, false to take it out of native simulation
     * @return true if the body has a registered native handle, false otherwise
     */
    public boolean setBodyEnabled(SimBody body, boolean enabled) {
        return body != null && bodies.contains(body) && backend.setBodyEnabled(body, enabled);
    }

    /**
     * Checks whether the registered handle participates in native simulation.
     *
     * @param body body to look up
     * @return true if the body is registered and enabled, false otherwise
     */
    public boolean bodyEnabled(SimBody body) {
        return body != null && bodies.contains(body) && backend.bodyEnabled(body);
    }

    private boolean ownsDynamicBody(SimBody body) {
        return body != null && bodies.contains(body) && backend.bodyEnabled(body)
                && body.inverseLinearMass() > 0f;
    }

    /**
     * Casts a ray in simulation-local space against the current native geometry
     * without refreshing the collision environment. A native hit on a collider
     * without a corresponding {@link SimBody} is not reported.
     *
     * @param origin ray start relative to the world anchor
     * @param direction ray direction; internally normalized without modifying the input
     * @param maximumDistance positive maximum ray length in simulation units
     * @return the hit on a registered body, or empty for a miss or invalid numeric input
     * @throws NullPointerException if {@code origin} or {@code direction} is null
     */
    public java.util.Optional<RayHit> raycast(Vector3f origin, Vector3f direction,
                                              float maximumDistance) {
        Objects.requireNonNull(origin, "origin");
        Vector3f normalized = new Vector3f(Objects.requireNonNull(direction, "direction"));
        if (!origin.isFinite() || !normalized.isFinite() || normalized.lengthSquared() <= Frames.EPSILON
                || !Float.isFinite(maximumDistance) || maximumDistance <= 0f) {
            return java.util.Optional.empty();
        }
        return backend.raycast(origin, normalized.normalize(), maximumDistance);
    }

    /**
     * Result of a capsule movement query, not a registered simulation body.
     *
     * @param feet mutable result vector giving the final feet position relative to the world anchor
     * @param grounded whether the native movement query found floor support
     */
    public record CharacterMotion(Vector3f feet, boolean grounded) {}

    /**
     * Slides an upright capsule along native collision geometry without advancing
     * the simulation clock. Before the query, an installed collision environment
     * receives the swept bounds in host-world coordinates.
     *
     * @param feet starting feet position relative to the world anchor
     * @param radius finite, positive capsule radius in simulation units
     * @param height finite total capsule height, at least twice the radius
     * @param floorNormalY minimum upward component of a floor normal, in {@code [0, 1]}
     * @param displacement requested finite movement in simulation-local axes
     * @return final feet position and floor-contact status
     * @throws NullPointerException if {@code feet} or {@code displacement} is null
     * @throws IllegalArgumentException if a numeric input is outside its supported range
     * @throws IllegalStateException if the world is closed or the native movement query fails
     */
    public CharacterMotion moveCharacter(Vector3fc feet, float radius, float height, float floorNormalY,
                                         Vector3fc displacement) {
        ensureOpen();
        Objects.requireNonNull(feet, "feet");
        Objects.requireNonNull(displacement, "displacement");
        if (!feet.isFinite() || !displacement.isFinite() || !Float.isFinite(radius) || radius <= 0
                || !Float.isFinite(height) || height < 2 * radius || !Float.isFinite(floorNormalY)
                || floorNormalY < 0 || floorNormalY > 1) {
            throw new IllegalArgumentException("Invalid capsule movement");
        }
        if (collisionEnvironment != null) {
            Vector3d start = new Vector3d(worldOrigin).add(feet.x(), feet.y(), feet.z());
            Vector3d end = new Vector3d(start).add(displacement.x(), displacement.y(), displacement.z());
            double width = radius + 0.05;
            Vector3d minimum = new Vector3d(start).min(end).sub(width, 0.05, width);
            Vector3d maximum = new Vector3d(start).max(end).add(width, height + 0.05, width);
            collisionEnvironment.updateQuery(this, minimum, maximum);
        }
        return backend.moveCharacter(feet, radius, height, floorNormalY, displacement);
    }

    /**
     * Creates a soft native joint from a kinematic anchor at the picked point to the body.
     * Only one drag can be active per world.
     *
     * @param body enabled body registered here with positive inverse linear mass
     * @param worldPoint initial grab point in coordinates relative to the world anchor
     * @return true if the drag starts; false if a drag is active, the target is ineligible, the point is non-finite, or native creation fails
     * @throws NullPointerException if either argument is null
     */
    public boolean beginDrag(SimBody body, Vector3f worldPoint) {
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(worldPoint, "worldPoint");
        if (!ownsDynamicBody(body) || !worldPoint.isFinite() || draggedBody != null) return false;
        if (!backend.beginDrag(body, worldPoint, dragSettings)) return false;
        draggedBody = body;
        return true;
    }

    /**
     * Starts a drag using the registered body and origin-relative point returned by a raycast.
     *
     * @param hit ray hit, or {@code null} for a miss
     * @return true if a drag starts, false for a miss or if {@link #beginDrag(SimBody, Vector3f)} declines it
     */
    public boolean beginDrag(RayHit hit) {
        return hit != null && beginDrag(hit.body(), hit.point());
    }

    /**
     * Moves the active kinematic anchor toward a new target. An absent drag or a non-finite position leaves it unchanged.
     *
     * @param worldTarget target position in coordinates relative to the world anchor
     * @param frameSeconds finite target interval in seconds; the native update uses at least 0.001 seconds
     * @throws NullPointerException if {@code worldTarget} is null
     */
    public void updateDragTarget(Vector3f worldTarget, float frameSeconds) {
        Objects.requireNonNull(worldTarget, "worldTarget");
        if (draggedBody == null || !worldTarget.isFinite()) return;
        backend.updateDrag(worldTarget, frameSeconds);
    }

    /** Releases the active drag joint and anchor. Calling again leaves the world unchanged. */
    public void endDrag() {
        backend.endDrag();
        draggedBody = null;
    }

    /**
     * Checks whether a drag has been started and not yet ended.
     *
     * @return true while the world tracks a dragged body
     */
    public boolean dragging() { return draggedBody != null; }
    /**
     * Looks up the body attached to the current drag.
     *
     * @return the registered body, or {@code null} when no drag is active
     */
    public SimBody draggedBody() { return draggedBody; }
    /**
     * Reads the settings used when the next drag joint is created.
     *
     * @return the current immutable settings
     */
    public DragSettings dragSettings() { return dragSettings; }
    /**
     * Selects settings for subsequent drags. Box3D uses {@link DragSettings#biasRate()}
     * as the native joint frequency at creation; an active joint keeps its tuning.
     *
     * @param settings settings for subsequent drag creation
     * @throws NullPointerException if {@code settings} is null
     */
    public void setDragSettings(DragSettings settings) {
        dragSettings = Objects.requireNonNull(settings, "dragSettings");
    }

    /**
     * Registers a static surface whose upper face satisfies {@code normal dot position = offset}
     * using the unit normal. The native collider is a wide, finite slab.
     *
     * @param normal outward direction in simulation axes; copied and normalized
     * @param offset signed distance from the simulation origin along the unit normal
     * @param friction finite contact friction, clamped to at least zero
     * @param restitution finite bounce coefficient, clamped to [0, 1]
     * @return handle for {@link #removePlaneCollider(PlaneCollider)}
     * @throws NullPointerException if {@code normal} is null
     * @throws IllegalArgumentException if the normal is non-finite or its squared length is at most {@link Frames#EPSILON}
     */
    public PlaneCollider addPlaneCollider(Vector3f normal, float offset,
                                          float friction, float restitution) {
        Vector3f normalized = new Vector3f(Objects.requireNonNull(normal, "normal"));
        if (!normalized.isFinite() || normalized.lengthSquared() <= Frames.EPSILON) {
            throw new IllegalArgumentException("plane normal must be finite and non-zero");
        }
        PlaneCollider plane = new PlaneCollider(normalized.normalize(), offset,
                Math.max(0f, friction), Math.clamp(restitution, 0f, 1f));
        backend.addPlane(plane);
        return plane;
    }

    /**
     * Registers an upward-facing static slab at the given simulation-local height.
     *
     * @param y height above the simulation origin along +Y
     * @param friction finite contact friction, clamped to at least zero
     * @param restitution finite bounce coefficient, clamped to [0, 1]
     * @return handle for {@link #removePlaneCollider(PlaneCollider)}
     */
    public PlaneCollider addGroundPlane(float y, float friction, float restitution) {
        return addPlaneCollider(new Vector3f(0f, 1f, 0f), y, friction, restitution);
    }

    /**
     * Destroys the native slab belonging to a plane handle.
     *
     * @param plane handle returned by this world; a null or unknown handle has no effect
     */
    public void removePlaneCollider(PlaneCollider plane) { backend.removePlane(plane); }
    /** Removes all plane and ground-plane slabs while retaining static boxes and environment meshes. */
    public void clearPlaneColliders() { backend.clearPlanes(); }

    /**
     * Registers an axis-aligned static box using copies of its corners.
     *
     * @param minimum finite lower corner in coordinates relative to the world anchor
     * @param maximum finite upper corner, strictly greater than the lower corner on every axis
     * @param friction finite contact friction, clamped to at least zero
     * @param restitution finite bounce coefficient, clamped to [0, 1]
     * @return handle for {@link #removeStaticBoxCollider(StaticBoxCollider)}
     * @throws NullPointerException if either corner is null
     * @throws IllegalArgumentException if a corner is non-finite or the box has nonpositive extent on any axis
     */
    public StaticBoxCollider addStaticBoxCollider(Vector3f minimum, Vector3f maximum,
                                                  float friction, float restitution) {
        Objects.requireNonNull(minimum, "minimum");
        Objects.requireNonNull(maximum, "maximum");
        if (!minimum.isFinite() || !maximum.isFinite()
                || maximum.x <= minimum.x || maximum.y <= minimum.y || maximum.z <= minimum.z) {
            throw new IllegalArgumentException("static box bounds must be finite and ordered");
        }
        StaticBoxCollider box = new StaticBoxCollider(minimum, maximum,
                Math.max(0f, friction), Math.clamp(restitution, 0f, 1f));
        backend.addStaticBox(box);
        return box;
    }

    /**
     * Destroys the native box belonging to this handle.
     *
     * @param box handle returned by this world; a null or unknown handle has no effect
     */
    public void removeStaticBoxCollider(StaticBoxCollider box) { backend.removeStaticBox(box); }
    /**
     * Removes all separately registered static boxes while retaining plane slabs and environment meshes.
     */
    public void clearStaticBoxColliders() { backend.clearStaticBoxes(); }

    /**
     * Registers an initially empty static mesh. Its cells can be populated without
     * changing the registered handle.
     *
     * @param friction contact friction, clamped to at least zero
     * @param restitution bounce coefficient, clamped to {@code [0, 1]}
     * @return mesh handle used to edit the retained cells or detach the mesh
     */
    public StaticEnvironmentMesh addEnvironmentMesh(float friction, float restitution) {
        StaticEnvironmentMesh mesh = new StaticEnvironmentMesh(
                Math.max(0f, friction), Math.clamp(restitution, 0f, 1f));
        backend.addEnvironmentMesh(mesh);
        return mesh;
    }

    /**
     * Detaches the mesh and synchronizes native environment meshes.
     * The detached handle retains its Java-side cells.
     *
     * @param mesh mesh handle returned by {@link #addEnvironmentMesh(float, float)}
     */
    public void removeEnvironmentMesh(StaticEnvironmentMesh mesh) { backend.removeEnvironmentMesh(mesh); }
    /**
     * Reads the provider used to refresh collision geometry before steps or capsule queries.
     *
     * @return the installed provider, or {@code null} when no provider is installed
     */
    public CollisionEnvironment collisionEnvironment() { return collisionEnvironment; }

    /**
     * Replaces the environment provider. When replacing or clearing an
     * {@link AutoCloseable} provider, closes it before installing the new one.
     * Setting the same instance again leaves it open.
     *
     * @param environment new provider, or {@code null} to detach the current one
     * @throws IllegalStateException if closing the previous provider throws an exception;
     *                               the replacement is not installed
     */
    public void setCollisionEnvironment(CollisionEnvironment environment) {
        if (collisionEnvironment == environment) return;
        if (collisionEnvironment instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception exception) {
                throw new IllegalStateException("Failed to detach the previous collision environment", exception);
            }
        }
        collisionEnvironment = environment;
    }

    /**
     * Adds a native filter joint suppressing contacts between two distinct registered bodies.
     * A body without a registered native handle leaves the filters unchanged.
     *
     * @param bodyA first registered body
     * @param bodyB second registered body, distinct from the first
     * @throws NullPointerException if either body is null
     */
    public void excludePair(SimBody bodyA, SimBody bodyB) {
        backend.excludePair(Objects.requireNonNull(bodyA, "bodyA"),
                Objects.requireNonNull(bodyB, "bodyB"));
    }

    /**
     * Reads the acceleration applied to bodies with a gravity scale of one.
     *
     * @return a copy in simulation axes, in distance units per second squared
     */
    public Vector3f gravity() { return new Vector3f(gravity); }
    /**
     * Sets the acceleration vector for the native world; per-body scales multiply this vector.
     *
     * @param value finite acceleration in simulation axes, in distance units per second squared; copied on assignment
     * @throws NullPointerException if {@code value} is null
     */
    public void setGravity(Vector3f value) {
        gravity.set(Objects.requireNonNull(value, "gravity"));
        backend.setGravity(gravity);
    }

    /**
     * Reads the legacy iteration setting. Box3D uses {@link #substepCount()} to subdivide each fixed step.
     *
     * @return stored compatibility value, initially one
     */
    public int solverIterations() { return solverIterations; }
    /**
     * Stores the compatibility setting. To change how Box3D solves a fixed step, use {@link #setSubstepCount(int)}.
     *
     * @param value legacy iteration count in [1, 128]
     * @throws IllegalArgumentException if {@code value} lies outside [1, 128]
     */
    public void setSolverIterations(int value) {
        if (value < 1 || value > 128) throw new IllegalArgumentException("solverIterations must be within [1, 128]");
        solverIterations = value;
    }

    /**
     * Reads the switch controlling simulation contact masks on registered bodies.
     *
     * @return true if the bodies' authored masks are active
     */
    public boolean collisionsEnabled() { return collisionsEnabled; }
    /**
     * Applies the authored category masks to registered bodies, or masks out simulation contacts.
     * Ray and capsule queries can still test geometry while contacts are disabled.
     *
     * @param enabled true to use the bodies' authored collision masks, false to clear their simulation masks
     */
    public void setCollisionsEnabled(boolean enabled) {
        collisionsEnabled = enabled;
        backend.setCollisionsEnabled(enabled);
    }

    /**
     * Reads the world's continuous collision detection setting.
     *
     * @return true if native continuous collision detection is enabled
     */
    public boolean continuousCollisionEnabled() { return continuousCollisionEnabled; }
    /**
     * Updates native continuous collision detection and the bullet flag on registered bodies.
     * New bodies use the selected setting.
     *
     * @param enabled true to enable continuous collision detection, false to disable it
     */
    public void setContinuousCollisionEnabled(boolean enabled) {
        continuousCollisionEnabled = enabled;
        backend.setContinuousEnabled(enabled);
    }

    /**
     * Reads the world's default policy for collisions among registered bodies.
     *
     * @return true when the default policy allows self-collision subject to pair and body filters
     */
    public boolean selfCollisionsEnabled() { return selfCollisionsEnabled; }
    /**
     * Changes the default self-collision group on registered bodies. Explicit negative groups
     * keep their exclusions, and authored secondary bodies keep their category and mask filters.
     *
     * @param enabled false to put otherwise ungrouped eligible bodies in a shared non-colliding group
     */
    public void setSelfCollisionsEnabled(boolean enabled) {
        selfCollisionsEnabled = enabled;
        backend.setSelfCollisionsEnabled(enabled);
    }

    /**
     * Counts native shape contacts with manifolds between non-static bodies, counting each contact once.
     * Multiple shapes on a body can contribute multiple contacts.
     *
     * @return number of reported non-static contacts, not the number of manifold points
     */
    public int selfContactCount() { return backend.contactSummary().bodyContacts(); }
    /**
     * Counts registered non-static bodies with at least one native manifold against static geometry.
     *
     * @return number of such bodies, counting each at most once
     */
    public int staticContactBodyCount() { return backend.contactSummary().staticBodies(); }

    /**
     * Reads a snapshot of native contact points from the perspective of a body.
     *
     * @param body registered body whose contacts to inspect
     * @return an immutable list; empty for a null or unregistered body or when there are no reported points
     * @throws IllegalStateException if the world is closed
     */
    public List<BodyContact> contacts(SimBody body) {
        ensureOpen();
        if (body == null || !bodies.contains(body)) return List.of();
        return backend.contacts(body);
    }
    /**
     * Reads the minimum impact speed used for restitution.
     *
     * @return current threshold in distance units per second, initially one
     */
    public float restitutionThreshold() { return restitutionThreshold; }
    /**
     * Sets the speed below which Box3D suppresses contact bounce.
     *
     * @param threshold finite, nonnegative impact-speed threshold in distance units per second
     * @throws IllegalArgumentException if the threshold is negative or non-finite
     */
    public void setRestitutionThreshold(float threshold) {
        if (!Float.isFinite(threshold) || threshold < 0f) {
            throw new IllegalArgumentException("restitution threshold must be finite and non-negative");
        }
        restitutionThreshold = threshold;
        backend.setRestitutionThreshold(threshold);
    }

    /**
     * Reads the rate used to turn elapsed time into fixed steps.
     *
     * @return fixed steps per second, initially 120
     */
    public float simulationHertz() { return simulationHertz; }
    /**
     * Sets the fixed-step frequency and clears the accumulated fractional step, even when
     * reselecting the same frequency. The total dropped time is retained.
     *
     * @param value finite fixed steps per second, from 10 through 1000
     * @throws IllegalArgumentException if the frequency is non-finite or outside [10, 1000]
     */
    public void setSimulationHertz(float value) {
        if (!Float.isFinite(value) || value < 10f || value > 1000f) {
            throw new IllegalArgumentException("simulationHertz must be finite and within [10, 1000]");
        }
        simulationHertz = value;
        accumulatedTime = 0f;
    }

    /**
     * Reads the number of subdivisions given to Box3D for each fixed step.
     *
     * @return native subdivisions per fixed step
     */
    public int substepCount() { return substepCount; }
    /**
     * Selects how finely Box3D subdivides each subsequent fixed step. Driver callbacks
     * still run once per fixed step, rather than once per native subdivision.
     *
     * @param value native subdivisions per fixed step, from 1 through 50
     * @throws IllegalArgumentException if the value lies outside [1, 50]
     */
    public void setSubstepCount(int value) {
        if (value < 1 || value > 50) throw new IllegalArgumentException("substepCount must be within [1, 50]");
        substepCount = value;
    }

    /**
     * Reads the world tuning used when creating ball joints.
     *
     * @return constraint frequency in hertz, initially 60
     */
    public float constraintHertz() { return constraintHertz; }
    /**
     * Reads the world damping ratio used when creating ball joints.
     *
     * @return dimensionless damping ratio, initially two
     */
    public float constraintDampingRatio() { return constraintDampingRatio; }
    /**
     * Recreates registered ball joints with the new tuning and uses it for future ball joints.
     * Generic {@link PhysicsJoint} definitions supply their own tuning.
     *
     * @param hertz finite, nonnegative constraint frequency in hertz
     * @param dampingRatio finite, nonnegative, dimensionless constraint damping ratio
     * @throws IllegalArgumentException if either value is negative or non-finite
     */
    public void setConstraintTuning(float hertz, float dampingRatio) {
        if (!Float.isFinite(hertz) || hertz < 0f
                || !Float.isFinite(dampingRatio) || dampingRatio < 0f) {
            throw new IllegalArgumentException("constraint tuning must be finite and non-negative");
        }
        constraintHertz = hertz;
        constraintDampingRatio = dampingRatio;
        backend.setConstraintTuning(hertz, dampingRatio);
    }

    /**
     * Sets the native maximum linear speed. The angular setting is retained by this Java
     * adapter; only the linear cap is forwarded to Box3D.
     *
     * @param linear finite, positive native linear speed limit in distance units per second
     * @param angular finite, positive angular speed setting in radians per second, stored by the adapter
     * @throws IllegalArgumentException if either value is nonpositive or non-finite
     */
    public void setSpeedLimits(float linear, float angular) {
        if (!Float.isFinite(linear) || linear <= 0f || !Float.isFinite(angular) || angular <= 0f) {
            throw new IllegalArgumentException("speed limits must be finite and positive");
        }
        maxLinearSpeed = linear;
        maxAngularSpeed = angular;
        backend.setMaximumLinearSpeed(linear);
    }

    /**
     * Reads the catch-up budget for a single {@link #step(float, KinematicDriver)} call.
     *
     * @return maximum fixed steps per update, initially 12
     */
    public int maxFixedStepsPerUpdate() { return maxFixedStepsPerUpdate; }
    /**
     * Limits the number of whole fixed steps one update may run. Time beyond this budget
     * is accounted for in {@link #droppedSimulationTime()}, retaining a fractional remainder.
     *
     * @param maximum maximum fixed steps per update, from 1 through 1000
     * @throws IllegalArgumentException if the value lies outside [1, 1000]
     */
    public void setMaxFixedStepsPerUpdate(int maximum) {
        if (maximum < 1 || maximum > 1000) {
            throw new IllegalArgumentException("maxFixedStepsPerUpdate must be within [1, 1000]");
        }
        maxFixedStepsPerUpdate = maximum;
    }

    /**
     * Reads the number of fixed steps selected by the most recent update.
     *
     * @return fixed step count, including zero when the update advanced no steps
     */
    public int lastFixedStepCount() { return lastFixedStepCount; }
    /**
     * Reads the cumulative elapsed time discarded by the fixed-step catch-up limit.
     *
     * @return dropped seconds since construction or the last {@link #resetState()}
     */
    public float droppedSimulationTime() { return droppedSimulationTime; }
    /**
     * Computes the fraction of a fixed step left after the most recent time accumulation.
     *
     * @return interpolation factor in [0, 1]
     */
    public float interpolationAlpha() { return Math.clamp(accumulatedTime * simulationHertz, 0f, 1f); }
    /**
     * Reads the sleep summary from the last update that ran fixed steps. It is set when sleep is enabled,
     * no drag is active and every enabled dynamic body is asleep, with at least one such body.
     *
     * @return the cached sleep flag; {@link #wake()} and {@link #resetState()} clear it
     */
    public boolean sleeping() { return sleeping; }
    /**
     * Reads the accumulated stepped time in consecutive updates whose final summary marked the world sleeping.
     *
     * @return simulated seconds; waking, resetting or ending a stepped update awake clears the counter
     */
    public float sleepTime() { return sleepTime; }
    /**
     * Reads the world setting that allows the native solver to put bodies to sleep.
     *
     * @return true if sleeping is enabled
     */
    public boolean sleepingEnabled() { return sleepingEnabled; }
    /**
     * Changes the native sleep setting. Disabling it also clears the world sleep summary
     * and wakes its enabled bodies.
     *
     * @param enabled true to allow Box3D to put resting bodies to sleep
     */
    public void setSleepingEnabled(boolean enabled) {
        sleepingEnabled = enabled;
        backend.setSleepingEnabled(enabled);
        if (!enabled) wake();
    }

    /**
     * Derives a point-speed threshold for each body as its linear threshold plus the angular
     * threshold times its largest shape bounding radius. Applies to existing and future bodies.
     * Box3D supplies its own sleep delay.
     *
     * @param linearSpeed finite, nonnegative linear speed in distance units per second
     * @param angularSpeed finite, nonnegative angular speed in radians per second
     * @param delaySeconds finite, nonnegative legacy delay in seconds; validated but not applied to the native solver
     * @throws IllegalArgumentException if any argument is negative or non-finite
     */
    public void setSleepingThresholds(float linearSpeed, float angularSpeed, float delaySeconds) {
        if (!Float.isFinite(linearSpeed) || linearSpeed < 0f
                || !Float.isFinite(angularSpeed) || angularSpeed < 0f
                || !Float.isFinite(delaySeconds) || delaySeconds < 0f) {
            throw new IllegalArgumentException("sleep thresholds must be finite and non-negative");
        }
        backend.setSleepingThresholds(linearSpeed, angularSpeed);
    }

    /** Wakes the enabled bodies and immediately clears the cached sleep flag and sleeping duration. */
    public void wake() {
        sleeping = false;
        sleepTime = 0f;
        backend.wake();
    }

    /**
     * Clears the accumulated time, step and drop counters, cached sleep state and active drag.
     * Registered bodies and joints, poses and velocities are retained.
     */
    public void resetState() {
        accumulatedTime = 0f;
        lastFixedStepCount = 0;
        droppedSimulationTime = 0f;
        sleeping = false;
        sleepTime = 0f;
        endDrag();
    }

    /**
     * Accumulates elapsed time and runs the available fixed steps up to this
     * world's per-update limit, discarding excess elapsed time. Refreshes the
     * collision environment once before the first step of the update, if any.
     *
     * @param deltaSeconds elapsed seconds; a nonpositive or non-finite value advances no steps
     * @param driver controller hook invoked before each fixed step
     * @throws NullPointerException if {@code driver} is null
     * @throws IllegalStateException if the world is closed
     */
    public void step(float deltaSeconds, KinematicDriver driver) {
        ensureOpen();
        Objects.requireNonNull(driver, "driver");
        lastFixedStepCount = 0;
        if (bodies.isEmpty() || !(deltaSeconds > 0f) || !Float.isFinite(deltaSeconds)) return;
        float fixedTimeStep = 1f / simulationHertz;
        accumulatedTime += deltaSeconds;
        float maximumAccepted = maxFixedStepsPerUpdate * fixedTimeStep;
        if (accumulatedTime > maximumAccepted) {
            float remainder = accumulatedTime % fixedTimeStep;
            if (fixedTimeStep - remainder <= Frames.EPSILON) remainder = 0f;
            droppedSimulationTime += Math.max(0f, accumulatedTime - maximumAccepted - remainder);
            accumulatedTime = maximumAccepted + remainder;
        }
        int count = Math.min((int)Math.floor((accumulatedTime + Frames.EPSILON) / fixedTimeStep),
                maxFixedStepsPerUpdate);
        accumulatedTime = Math.max(0f, accumulatedTime - count * fixedTimeStep);
        lastFixedStepCount = count;
        if (count == 0) return;

        if (collisionEnvironment != null) collisionEnvironment.update(this);
        for (int index = 0; index < count; index++) {
            // Controllers may enqueue Box3D forces, which are cleared after
            // each native step, so evaluate them once per fixed step too.
            driver.beginStep(this);
            for (SimBody body : bodies) {
                body.interpolationPositionRef().set(body.positionRef());
                body.interpolationRotationRef().set(body.rotationRef()).normalize();
            }
            backend.step(fixedTimeStep, substepCount, driver);
        }
        sleeping = sleepingEnabled && draggedBody == null && backend.sleeping();
        sleepTime = sleeping ? sleepTime + count * fixedTimeStep : 0f;
    }

    /**
     * Detaches the environment and releases the native world. Repeated calls
     * after successful closure have no effect.
     *
     * @throws IllegalStateException if detaching the previous environment fails
     */
    @Override
    public void close() {
        if (closed) return;
        setCollisionEnvironment(null);
        backend.close();
        closed = true;
    }

    private void ensureOpen() {
        if (closed) throw new IllegalStateException("physics world is closed");
    }
}

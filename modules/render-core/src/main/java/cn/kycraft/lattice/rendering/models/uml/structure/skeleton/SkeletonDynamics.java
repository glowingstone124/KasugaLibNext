package cn.kycraft.lattice.rendering.models.uml.structure.skeleton;

import org.joml.Vector3f;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Format-neutral, shared definitions. All mutable pose/solver state belongs to an instance. */
public final class SkeletonDynamics {
    public static final SkeletonDynamics EMPTY = new SkeletonDynamics(Physics.EMPTY, List.of());

    private final Physics physics;
    private final Map<Bone, BonePoseConstraint> poseConstraints;

    public SkeletonDynamics(Physics physics) {
        this(physics, List.of());
    }

    public SkeletonDynamics(Physics physics, List<BonePoseConstraint> poseConstraints) {
        this.physics = Objects.requireNonNull(physics, "physics");
        Map<Bone, BonePoseConstraint> byTarget = new java.util.IdentityHashMap<>();
        for (BonePoseConstraint constraint : poseConstraints) {
            if (byTarget.put(constraint.bone(), constraint) != null) {
                throw new IllegalArgumentException("duplicate bone pose constraint");
            }
        }
        this.poseConstraints = java.util.Collections.unmodifiableMap(byTarget);
    }

    public Physics physics() { return physics; }
    public Map<Bone, BonePoseConstraint> poseConstraints() { return poseConstraints; }

    /** Inherits a weighted local pose delta; negative weights support counter-rotation. */
    public record TransformInheritance(Bone source, float weight, boolean translation, boolean rotation) {
        public TransformInheritance {
            Objects.requireNonNull(source, "source");
            if (!Float.isFinite(weight) || (!translation && !rotation)) {
                throw new IllegalArgumentException("invalid transform inheritance");
            }
        }
    }

    /** Authored pose constraints, applied before IK and physics. fixedAxis is local to the bone. */
    public record BonePoseConstraint(Bone bone, TransformInheritance inheritance, Vector3f fixedAxis) {
        public BonePoseConstraint {
            Objects.requireNonNull(bone, "bone");
            if (inheritance == null && fixedAxis == null) {
                throw new IllegalArgumentException("empty bone pose constraint");
            }
            if (fixedAxis != null) {
                fixedAxis = vector(fixedAxis);
                if (fixedAxis.lengthSquared() < 1e-8f) throw new IllegalArgumentException("zero fixed axis");
                fixedAxis.normalize();
            }
        }
        @Override public Vector3f fixedAxis() { return fixedAxis == null ? null : new Vector3f(fixedAxis); }
        public boolean hasFixedAxis() { return fixedAxis != null; }
        /** Copies into runtime scratch without allocating a vector on each bone evaluation. */
        public Vector3f fixedAxis(Vector3f destination) { return destination.set(fixedAxis); }
    }

    /** Positions and shape dimensions use unitScale; angular values always use radians. */
    public record Physics(List<RigidBody> bodies, List<Joint> joints, Vector3f unitScale,
                          boolean profileRequired, boolean affineWriteback,
                          float profileRadiusScale, Set<Bone> bindPoseFollowers) {
        public static final Physics EMPTY = new Physics(List.of(), List.of(), new Vector3f(1),
                false, true, 1f, Set.of());
        public Physics {
            bodies = List.copyOf(bodies);
            joints = List.copyOf(joints);
            unitScale = vector(unitScale);
            if (unitScale.x <= 0 || unitScale.y <= 0 || unitScale.z <= 0
                    || !Float.isFinite(profileRadiusScale) || profileRadiusScale <= 0) {
                throw new IllegalArgumentException("physics scales must be positive");
            }
            bindPoseFollowers = Set.copyOf(bindPoseFollowers);
        }
        @Override public Vector3f unitScale() { return new Vector3f(unitScale); }
    }

    /**
     * Authored shape, bind pose and material for one skeleton physics body. Its index in
     * {@link Physics#bodies()} identifies it in joints and profiles. The definition holds the
     * supplied bone reference and snapshots all three vectors; stepping a ragdoll changes its
     * runtime body, not this record. Position and size are in authoring units, before the
     * containing physics definition's per-axis unit scale is applied.
     *
     * @param name authored body name, which may be empty
     * @param alias alternate authored name, which may be empty
     * @param bone associated bone, or {@code null} for an unattached body
     * @param collisionGroup collision category index, from 0 through 63 inclusive
     * @param nonCollisionMask 32-bit pattern of groups to exclude; set bits denote exclusions
     * @param shape {@link #SPHERE}, {@link #BOX} or {@link #CAPSULE}
     * @param size nonnegative dimensions: X radius for a sphere, XYZ half-extents for a box,
     *             or X radius and Y cylinder-section height for a local-Y capsule
     * @param position initial body origin in model coordinates, before unit scaling
     * @param rotation initial body orientation as XYZ Euler angles in radians
     * @param mass authored nonnegative mass; the motion mode also affects the runtime inverse mass
     * @param linearDamping nonnegative linear damping rate
     * @param angularDamping nonnegative angular damping rate
     * @param restitution nonnegative contact restitution coefficient
     * @param friction nonnegative contact friction coefficient
     * @param mode {@link #KINEMATIC}, {@link #DYNAMIC} or {@link #DYNAMIC_ROTATION}
     */
    public record RigidBody(String name, String alias, Bone bone, int collisionGroup,
                            int nonCollisionMask, int shape, Vector3f size, Vector3f position,
                            Vector3f rotation, float mass, float linearDamping,
                            float angularDamping, float restitution, float friction, int mode) {
        /**
         * Shape identifiers: {@code SPHERE} uses the X radius, {@code BOX} the XYZ half-extents,
         * and {@code CAPSULE} the X radius and the full height between cap centers along local Y.
         */
        public static final int SPHERE = 0, BOX = 1, CAPSULE = 2;
        /**
         * Motion modes: {@code KINEMATIC} follows the target pose; {@code DYNAMIC} requests
         * physics-driven motion; {@code DYNAMIC_ROTATION} requests dynamic motion with
         * rotation-only bone writeback on the ordinary authored-body path.
         */
        public static final int KINEMATIC = 0, DYNAMIC = 1, DYNAMIC_ROTATION = 2;
        /**
         * Stores the supplied values without substituting shape or material defaults. Each vector
         * must be finite and is copied. Zero dimensions and zero mass are accepted here;
         * creating a usable runtime collision shape is a separate operation.
         *
         * @param name non-null body name
         * @param alias non-null alternate name
         * @param bone bone reference to retain, or {@code null}
         * @param collisionGroup category index in [0, 63]
         * @param nonCollisionMask group-exclusion bits; any {@code int} pattern is accepted
         * @param shape sphere, box or capsule identifier
         * @param size finite, componentwise nonnegative shape dimensions
         * @param position finite authored model-space origin
         * @param rotation finite XYZ Euler angles in radians
         * @param mass finite, nonnegative mass
         * @param linearDamping finite, nonnegative linear damping rate
         * @param angularDamping finite, nonnegative angular damping rate
         * @param restitution finite, nonnegative restitution
         * @param friction finite, nonnegative friction
         * @param mode kinematic, dynamic or dynamic-rotation identifier
         * @throws NullPointerException if either name or any vector is null
         * @throws IllegalArgumentException if a vector is non-finite, a dimension is negative, a
         *         category, shape or mode is out of range, or a material value is non-finite or negative
         */
        public RigidBody {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(alias, "alias");
            size = vector(size); position = vector(position); rotation = vector(rotation);
            if (shape < SPHERE || shape > CAPSULE || mode < KINEMATIC || mode > DYNAMIC_ROTATION
                    || collisionGroup < 0 || collisionGroup > 63 || size.x < 0 || size.y < 0 || size.z < 0) {
                throw new IllegalArgumentException("invalid rigid body shape, mode, layer or dimensions");
            }
            for (float value : new float[]{mass, linearDamping, angularDamping, restitution, friction}) {
                if (!Float.isFinite(value) || value < 0) throw new IllegalArgumentException("invalid body material");
            }
        }
        /**
         * Copies the unscaled shape dimensions.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f size() { return new Vector3f(size); }
        /**
         * Copies the authored body origin in model units.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f position() { return new Vector3f(position); }
        /**
         * Copies the XYZ body orientation in radians.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f rotation() { return new Vector3f(rotation); }
    }

    /**
     * Authored connection between two entries in {@link Physics#bodies()}. The frame and
     * per-axis limits and springs are definition data, not current solver state. In particular,
     * the Box3D adapter maps angular limits to a spherical cone and twist interval; these
     * vectors do not promise six independently driven native axes. Position and linear
     * bounds use authoring units; orientation and angular bounds are in radians.
     *
     * @param name authored joint name, which may be empty
     * @param alias alternate authored name, which may be empty
     * @param rigidBodyA index of the first body in the containing definition
     * @param rigidBodyB index of the second body in the containing definition
     * @param position model-space joint origin before unit scaling
     * @param rotation joint frame orientation as XYZ Euler angles
     * @param positionMin authored lower translation bound along each joint axis
     * @param positionMax authored upper translation bound along each joint axis
     * @param rotationMin authored lower angular bound along each joint axis
     * @param rotationMax authored upper angular bound along each joint axis
     * @param positionSpring authored per-axis linear spring parameters
     * @param rotationSpring authored per-axis angular spring parameters
     */
    public record Joint(String name, String alias, int rigidBodyA, int rigidBodyB,
                        Vector3f position, Vector3f rotation, Vector3f positionMin,
                        Vector3f positionMax, Vector3f rotationMin, Vector3f rotationMax,
                        Vector3f positionSpring, Vector3f rotationSpring) {
        /**
         * Snapshots all eight vectors without sorting bounds or deriving defaults. Construction
         * does not resolve body indices: the skeleton dynamics builder checks that the endpoints
         * are distinct entries in the chosen body list when it builds the definition.
         *
         * @param name non-null joint name
         * @param alias non-null alternate name
         * @param rigidBodyA first authored body index
         * @param rigidBodyB second authored body index
         * @param position finite joint-frame origin in model units
         * @param rotation finite XYZ Euler angles in radians
         * @param positionMin finite lower translation bounds
         * @param positionMax finite upper translation bounds
         * @param rotationMin finite lower angular bounds in radians
         * @param rotationMax finite upper angular bounds in radians
         * @param positionSpring finite linear spring parameters
         * @param rotationSpring finite angular spring parameters
         * @throws NullPointerException if either name or any vector is null
         * @throws IllegalArgumentException if any vector component is non-finite
         */
        public Joint {
            Objects.requireNonNull(name, "name"); Objects.requireNonNull(alias, "alias");
            position = vector(position); rotation = vector(rotation);
            positionMin = vector(positionMin); positionMax = vector(positionMax);
            rotationMin = vector(rotationMin); rotationMax = vector(rotationMax);
            positionSpring = vector(positionSpring); rotationSpring = vector(rotationSpring);
        }
        /**
         * Copies the authored joint origin in model units.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f position() { return new Vector3f(position); }
        /**
         * Copies the XYZ joint-frame orientation in radians.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f rotation() { return new Vector3f(rotation); }
        /**
         * Copies the lower translation bounds in model units.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f positionMin() { return new Vector3f(positionMin); }
        /**
         * Copies the upper translation bounds in model units.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f positionMax() { return new Vector3f(positionMax); }
        /**
         * Copies the lower angular bounds in radians.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f rotationMin() { return new Vector3f(rotationMin); }
        /**
         * Copies the upper angular bounds in radians.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f rotationMax() { return new Vector3f(rotationMax); }
        /**
         * Copies the per-axis linear spring parameters.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f positionSpring() { return new Vector3f(positionSpring); }
        /**
         * Copies the per-axis angular spring parameters.
         *
         * @return a new mutable vector independent of the definition
         */
        @Override public Vector3f rotationSpring() { return new Vector3f(rotationSpring); }
    }

    private static Vector3f vector(Vector3f value) {
        Vector3f copy = new Vector3f(Objects.requireNonNull(value, "vector"));
        if (!copy.isFinite()) throw new IllegalArgumentException("non-finite vector");
        return copy;
    }
}

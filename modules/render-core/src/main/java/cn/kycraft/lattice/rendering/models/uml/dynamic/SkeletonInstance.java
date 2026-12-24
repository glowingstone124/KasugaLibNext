package cn.kycraft.lattice.rendering.models.uml.dynamic;

import cn.kycraft.lattice.rendering.models.uml.bridge.Bridge;
import cn.kycraft.lattice.rendering.models.uml.framework.render.ModelGeometryAdapter;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.math.BoneContext;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.SkeletonInstanceData;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.CalikoIkSolver;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.compat.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseAccess;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkPoseWriter;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver.IkSolverRegistry;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.SkeletonRagdoll;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.ModelPhysicsScene;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.box3d.NativeBox3D;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics.BonePoseConstraint;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.SkeletonDynamics.TransformInheritance;
import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import lombok.NonNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;

import java.util.*;
import java.util.function.Consumer;

/**
 * Mutable pose state for one {@link ModelInstance}.
 *
 * <p>Holds local, evaluated and absolute bone transforms, IK targets, per-bone visibility and the
 * optional physics adapter. Bone evaluation propagates parent-first transforms and supports
 * floating-origin world coordinates so short bones stay precise far from the world origin.</p>
 */
@Getter
public class SkeletonInstance implements AutoCloseable {

    /** Motion policy of this skeleton; joint constraints remain active in both physical states. */
    public enum MotionState {
        /** Pose follows animation/IK inputs. */
        ANIMATED,
        /** Pose relaxes through dynamic physics. */
        RELAXED,
        /** Pose tracks an explicit bounded drive target. */
        DRIVEN
    }

    /**
     * Bounded pose tracking. A zero weight leaves a constrained, freely relaxing skeleton.
     *
     * @param frequencyHz drive frequency in hertz
     * @param dampingRatio damping ratio
     * @param maximumForce maximum linear force
     * @param maximumTorque maximum angular torque
     * @param weight blend weight in [0, 1]; zero leaves the skeleton freely relaxing
     */
    public record PoseDrive(float frequencyHz, float dampingRatio, float maximumForce,
                            float maximumTorque, float weight) {
        /**
         * Creates a bounded drive. A zero force, torque, frequency or weight is accepted.
         *
         * @param frequencyHz drive frequency in hertz
         * @param dampingRatio non-negative damping ratio
         * @param maximumForce upper limit on the linear force
         * @param maximumTorque upper limit on the angular torque
         * @param weight drive blend in the inclusive range zero to one
         * @throws IllegalArgumentException if any value is negative or non-finite, or if the weight exceeds one
         */
        public PoseDrive {
            for (float value : new float[]{frequencyHz, dampingRatio, maximumForce, maximumTorque, weight}) {
                if (!Float.isFinite(value) || value < 0f) {
                    throw new IllegalArgumentException("pose drive values must be finite and non-negative");
                }
            }
            if (weight > 1f) throw new IllegalArgumentException("pose drive weight must be within [0, 1]");
        }
    }

    /** Historical adapter type retained for compatibility; its lifetime belongs to this skeleton. */
    @Getter(lombok.AccessLevel.NONE)
    private SkeletonRagdoll relaxation;
    private PoseDrive poseDrive;
    private long poseTargetEpoch = -1;
    private boolean poseTargetReady;

    private final ModelInstance modelInstance;
    private final Skeleton skeleton;

    private final HashMap<Bone, Transform> transforms;
    private final HashMap<Bone, Transform> absoluteTransforms;
    private final HashMap<Bone, Transform> evaluatedTransforms;
    /** Identity map reuses its backing storage; false = visiting, true = evaluated this pass. */
    @Getter(lombok.AccessLevel.NONE)
    private final Map<Bone, Boolean> localEvaluationState = new IdentityHashMap<>();
    private final HashMap<Bone, Transform> ikTransforms;
    private final HashMap<Bone, Transform> physicsTransforms;
    @Getter(lombok.AccessLevel.NONE)
    private final Map<Bone, Boolean> boneVisibility = new IdentityHashMap<>();
    @Getter(lombok.AccessLevel.NONE)
    private final Map<Bone, Boolean> poseBoneVisibility = new IdentityHashMap<>();
    @Getter(lombok.AccessLevel.NONE)
    private Mesh[] renderMeshes;
    private final HashMap<String, Boolean> ikEnabled;
    private final HashMap<String, IkTarget> ikTargets;
    private final HashMap<String, IkTarget> frameIkTargets;
    private final Set<Bone> dirtyBones;
    @Getter(lombok.AccessLevel.NONE)
    private final Set<Bone> affectedBones = Collections.newSetFromMap(new IdentityHashMap<>());
    @Getter(lombok.AccessLevel.NONE)
    private Set<Bone> lastDirtyBones;

    /** BFS work queue; bones only — parent absolutes are read from {@link #absoluteTransforms}. */
    private final ArrayDeque<Bone> updateQueue = new ArrayDeque<>();
    /** Scratch for bind∘morph composition; single-threaded per instance. */
    private final Transform composeScratch = new Transform();
    /** Shared read-only identity for bones without an authored local transform. */
    private static final Transform IDENTITY_TRANSFORM = new Transform();

    // Preallocated scratch for grant/fixed-axis/IK math — these run per bone
    // per evaluation, so per-call allocation would dominate frame cost.
    private final Vector3f grantPositionScratch = new Vector3f();
    private final Quaternionf grantSlerpScratch = new Quaternionf();
    private final Vector3f fixedAxisDirScratch = new Vector3f();
    private final Quaternionf fixedAxisRotScratch = new Quaternionf();
    private final Quaternionf fixedAxisTwistScratch = new Quaternionf();
    private final Vector3f fixedAxisVecScratch = new Vector3f();
    private final Vector3f fixedAxisPosScratch = new Vector3f();
    private final Vector3f fixedAxisScaleScratch = new Vector3f();
    private final Matrix4f fixedAxisMatrixScratch = new Matrix4f();
    private final Matrix4f anchorDeltaScratch = new Matrix4f();
    private final Matrix4f anchorBlendScratch = new Matrix4f();
    @Getter(lombok.AccessLevel.NONE)
    private final CalikoIkSolver ikSolver;
    @Getter(lombok.AccessLevel.NONE)
    private final IkRuntime ikRuntime;
    @Getter(lombok.AccessLevel.NONE)
    private final RuntimePose runtimePose;
    @Getter(lombok.AccessLevel.NONE)
    private final BoundIkRig boundIkRig;
    @Getter(lombok.AccessLevel.NONE)
    private final Map<String,CalikoIkSolver.SolveResult> legacySolveResults = new LinkedHashMap<>();
    private boolean closed;

    /**
     * Bumped by every pose-input mutation (bone locals, root, IK targets,
     * physics writeback). Lets physics skip redundant kinematic re-evaluation
     * without tracking individual mutators.
     */
    @Getter
    private long mutationEpoch;

    @NonNull
    private Transform transform;

    /**
     * High-precision world anchor used when bone matrices are evaluated in a
     * nearby local coordinate system. Keeping this separate from the float
     * root matrix prevents large Minecraft coordinates from quantizing short
     * bones before skinning or physics sees them.
     */
    private final Vector3d worldOrigin = new Vector3d();
    private boolean floatingOriginEnabled;

    private SkeletonInstanceData data;

    private boolean shouldUpdate;
    private boolean fullUpdateRequested;
    private boolean lastFullUpdate;
    private long version;

    /**
     * Creates and initially evaluates a pose using the skeleton's mounted IK rig and
     * {@linkplain IkSolverRegistry#defaults() the default solver registry}.
     *
     * @param instance owning model instance
     * @param skeleton skeleton whose bone layout and mounted rig are used
     * @param transform parent transform of the root bone, retained by reference;
     *                  {@code null} creates an identity transform
     * @param data optional per-instance data, retained by reference
     * @throws IllegalArgumentException if the mounted rig requires an algorithm outside the default registry
     */
    public SkeletonInstance(ModelInstance instance, Skeleton skeleton, @Nullable Transform transform, @Nullable SkeletonInstanceData data) {
        this(instance,skeleton,transform,data,skeleton.getIkRig(),IkSolverRegistry.defaults());
    }

    /**
     * Creates and initially evaluates a pose using the skeleton's mounted IK rig and
     * a caller-supplied solver registry.
     *
     * @param instance owning model instance
     * @param skeleton skeleton whose bone layout and mounted rig are used
     * @param transform parent transform of the root bone, retained by reference;
     *                  {@code null} creates an identity transform
     * @param data optional per-instance data, retained by reference
     * @param solvers registry providing the algorithms selected by the mounted rig
     * @throws IllegalArgumentException if the mounted rig requires an algorithm outside the registry
     */
    public SkeletonInstance(ModelInstance instance, Skeleton skeleton, @Nullable Transform transform,
            @Nullable SkeletonInstanceData data, IkSolverRegistry solvers) {
        this(instance,skeleton,transform,data,skeleton.getIkRig(),solvers);
    }

    /**
     * Creates and initially evaluates a pose, using the mounted rig when present or the supplied
     * rig otherwise. Use {@link Skeleton#addIkRig(BoundIkRig)} to combine rigs before creating
     * instances. The instance captures the selected binding, creates its own solver runtime
     * when a rig is selected, and releases that runtime through {@link #close()}.
     *
     * @param instance owning model instance
     * @param skeleton skeleton whose bone layout and mounted rig are used
     * @param transform parent transform of the root bone, retained by reference;
     *                  {@code null} creates an identity transform
     * @param data optional per-instance data, retained by reference
     * @param rig optional rig bound to this skeleton; when a rig is already mounted, pass that exact
     *            binding or {@code null} to use it
     * @param solvers registry providing the algorithms selected by the effective rig
     * @throws IllegalArgumentException if both rigs are present and are different objects, or an
     *         algorithm required by the selected rig is absent from the registry
     * @see IkRuntime#create(BoundIkRig, IkSolverRegistry)
     */
    public SkeletonInstance(ModelInstance instance, Skeleton skeleton, @Nullable Transform transform,
            @Nullable SkeletonInstanceData data, @Nullable BoundIkRig rig, IkSolverRegistry solvers) {
        this.modelInstance = instance;
        this.skeleton = skeleton;
        this.transform = transform != null ? transform : new Transform();
        shouldUpdate = false;
        this.transforms = new HashMap<>();
        this.absoluteTransforms = new HashMap<>();
        this.evaluatedTransforms = new HashMap<>();
        this.ikTransforms = new HashMap<>();
        this.physicsTransforms = new HashMap<>();
        this.ikEnabled = new HashMap<>();
        this.ikTargets = new HashMap<>();
        this.frameIkTargets = new HashMap<>();
        this.dirtyBones = Collections.newSetFromMap(new IdentityHashMap<>());
        this.lastDirtyBones = Collections.emptySet();
        this.data = data;
        this.fullUpdateRequested = true;
        this.lastFullUpdate = true;
        this.version = 0;
        BoundIkRig mounted = skeleton.getIkRig();
        if (rig != null && mounted != null && rig != mounted)
            throw new IllegalArgumentException("mount additional IK rigs on the Skeleton before creating SkeletonInstance");
        BoundIkRig effective = mounted != null ? mounted : rig;
        this.boundIkRig = effective;
        this.runtimePose = hasLegacyProfile(effective) ? new LegacyRuntimePose() : new RuntimePose();
        this.ikRuntime = boundIkRig == null ? null : IkRuntime.create(boundIkRig,solvers);
        this.ikSolver = CalikoIkSolver.facade(() -> Collections.unmodifiableMap(legacySolveResults));
        try {
            updateTransform();
        } catch (RuntimeException | Error failure) {
            if (ikRuntime != null) ikRuntime.close();
            throw failure;
        }
    }

    /**
     * Returns the ragdoll currently attached to this skeleton. An attached adapter is retained
     * when animation resumes; use {@link #getMotionState()} to distinguish that from active physics.
     *
     * @return the attached adapter, or {@code null} before attachment or after detachment
     */
    @Nullable
    public SkeletonRagdoll getRelaxation() { return relaxation; }

    /**
     * Returns the current motion policy.
     *
     * @return animated when the adapter is absent or disabled, driven for a positive active drive weight, otherwise relaxed
     */
    public MotionState getMotionState() {
        if (relaxation == null || !relaxation.enabled()) return MotionState.ANIMATED;
        return poseDrive != null && poseDrive.weight() > 0f ? MotionState.DRIVEN : MotionState.RELAXED;
    }

    /**
     * Releases the pose drive and enables physics relaxation. The first attachment uses the
     * default profile in a standalone world; an existing adapter retains its scene and profile.
     * Native joint, contact and bone constraints remain active.
     *
     * @return the active ragdoll, or {@code null} when the physics backend is unavailable
     */
    @Nullable
    public SkeletonRagdoll relax() {
        return activateRelaxation(relaxation == null ? null : relaxation.physicsScene(), null, false);
    }

    /**
     * Enables physics relaxation with the requested profile. An existing adapter's scene is
     * retained when switching profiles; the first attachment uses a standalone world.
     *
     * @param profile physics profile to apply
     * @return the active ragdoll, or {@code null} when the physics backend is unavailable
     */
    @Nullable
    public SkeletonRagdoll relax(@Nullable SkeletonRagdoll.Profile profile) {
        return activateRelaxation(relaxation == null ? null : relaxation.physicsScene(), profile, true);
    }

    /**
     * Joins a shared physics scene and returns the ragdoll adapter owned by this skeleton.
     *
     * @param scene open shared physics scene
     * @param profile physics profile to apply
     * @return the active ragdoll, or {@code null} when the physics backend is unavailable
     * @throws NullPointerException if {@code scene} is null
     * @throws IllegalStateException if {@code scene} is closed
     */
    @Nullable
    public SkeletonRagdoll relax(ModelPhysicsScene scene, @Nullable SkeletonRagdoll.Profile profile) {
        Objects.requireNonNull(scene, "scene");
        if (scene.closed()) throw new IllegalStateException("shared physics scene is closed");
        return activateRelaxation(scene, profile, true);
    }

    // Legacy ModelInstance enablePhysics explicitly selects a standalone world.
    SkeletonRagdoll relaxStandalone() { return activateRelaxation(null, null, false); }
    SkeletonRagdoll relaxStandalone(SkeletonRagdoll.Profile profile) {
        return activateRelaxation(null, profile, true);
    }

    private SkeletonRagdoll activateRelaxation(ModelPhysicsScene scene,
                                               SkeletonRagdoll.Profile profile, boolean replaceProfile) {
        modelInstance.requireOpen();
        if (!NativeBox3D.availableOrWarn()) return null;
        if (relaxation != null && replaceProfile && !Objects.equals(relaxation.profile(), profile)) {
            detachRelaxation();
        }
        if (relaxation == null) new SkeletonRagdoll(modelInstance, profile, scene);
        else if (relaxation.physicsScene() != scene) relaxation.moveTo(scene);
        poseDrive = null;
        relaxation.setEnabled(true);
        return relaxation;
    }

    /**
     * Drives the relaxed skeleton toward its animated pose using bounded forces. The current
     * ragdoll profile and physics scene are retained.
     *
     * @param drive bounded pose-drive settings
     * @return the active ragdoll, or {@code null} when the physics backend is unavailable
     */
    @Nullable
    public SkeletonRagdoll drivePose(PoseDrive drive) {
        Objects.requireNonNull(drive, "drive");
        modelInstance.requireOpen();
        if (relaxation == null && relax() == null) return null;
        relaxation.setEnabled(true);
        poseDrive = drive;
        return relaxation;
    }

    /** Returns to animated mode, stopping physics writeback. */
    public void resumeAnimation() {
        modelInstance.invalidatePreparedFrame();
        poseDrive = null;
        if (relaxation != null) relaxation.setEnabled(false);
    }

    /**
     * Detaches and closes the current ragdoll, clears the pose drive and invalidates the prepared
     * frame. To keep the adapter available for reuse, call {@link #resumeAnimation()} instead.
     */
    public void detachRelaxation() {
        modelInstance.invalidatePreparedFrame();
        poseDrive = null;
        SkeletonRagdoll previous = relaxation;
        relaxation = null;
        if (previous != null) previous.close();
    }

    /**
     * Adapter attachment hook, including legacy direct construction. Only one physical state may own a rig.
     *
     * @param adapter ragdoll registering its attachment
     * @throws NullPointerException if the adapter is null and no adapter is currently attached
     * @throws IllegalStateException if a different adapter is already attached
     */
    public void attachRelaxation(SkeletonRagdoll adapter) {
        if (relaxation != null && relaxation != adapter) {
            throw new IllegalStateException("skeleton already has a relaxation adapter");
        }
        relaxation = Objects.requireNonNull(adapter, "adapter");
    }

    /**
     * Releases the skeleton's reference when the supplied adapter is the one currently attached.
     * The adapter owns its own close operation; this hook clears the pose drive and invalidates
     * the prepared frame on a match.
     *
     * @param adapter adapter releasing its attachment
     */
    public void releaseRelaxation(SkeletonRagdoll adapter) {
        if (relaxation == adapter) {
            modelInstance.invalidatePreparedFrame();
            relaxation = null;
            poseDrive = null;
        }
    }

    /** Starts a standard pose evaluation; simulated output never becomes the next frame's input. */
    public void beginPoseEvaluation() {
        poseTargetReady = false;
        clearPhysicsTransforms();
        clearFrameIkTargets();
        modelInstance.getMorph().update();
    }

    /** Standard IK stage: all downstream modules see this frame's constrained animation target. */
    public void evaluatePoseTarget() {
        modelInstance.getMorph().update();
        updateTransform();
        poseTargetEpoch = mutationEpoch;
        poseTargetReady = true;
        if (relaxation != null && relaxation.enabled()) relaxation.captureAnimationTarget();
    }

    /**
     * Checks whether the pose target captured by {@link #evaluatePoseTarget()} can be reused.
     *
     * @return true when a target has been evaluated, its mutation epoch is still current and
     *         no updated morph bones are waiting to be consumed
     */
    public boolean hasCurrentPoseTarget() {
        return poseTargetReady && poseTargetEpoch == mutationEpoch && !isMorphUpdated();
    }

    /**
     * Post-multiplies the destination by the bone's cached morph transform, when present.
     * Leaves the destination unchanged when the cache has no transform for this bone.
     *
     * @param original bone used as the morph-cache key
     * @param dest caller-owned transform to compose in place
     */
    public void getMorphTransform(Bone original, Transform dest) {
        Transform t = modelInstance.getMorph().getCachedTransform(original);
        if (t == null) return;
        dest.mul(t);
    }

    /**
     * Evaluates the hierarchy from its current pose inputs and solves the mounted IK rig, if any.
     * The resulting pose advances the version observed by {@link #forEachChangedBone(long, Consumer)}.
     * Use {@link #updateTransformAfterPhysics()} for physics writeback with the existing IK corrections.
     *
     * @throws IllegalStateException if this instance or its mounted IK runtime is closed
     */
    public void updateTransform() {
        updateTransform(true);
    }

    /**
     * Rebuilds the final hierarchy after physics has replaced some local bone
     * transforms. The IK corrections were already solved while evaluating the
     * animation target, so solving them again here is both redundant and can
     * fight the physical pose.
     */
    public void updateTransformAfterPhysics() {
        updateTransform(false);
    }

    private void updateTransform(boolean solveIk) {
        requireIkOpen();
        boolean partial = collectUpdatedBones();
        if (solveIk) ikTransforms.clear();
        if (partial) {
            // A dirty ancestor already evaluates all its descendants.
            for (Bone bone : dirtyBones) {
                if (!affectedBones.contains(bone.getParent())) evaluateHierarchyFrom(bone, bone);
            }
        } else {
            evaluateHierarchy();
        }
        if (solveIk) {
            if (ikRuntime != null) {
                runtimePose.freezeBase();
                syncRuntimePositionTargets();
                ikRuntime.evaluate(runtimePose, runtimePose);
                publishLegacySolveResults();
            }
            if (hasIk()) evaluateHierarchy();
        }
        // Solving IK can move bones outside the authored dirty subtree. Publish the
        // complete pose to skinning/anchor consumers after that final hierarchy refresh.
        lastFullUpdate = !partial || solveIk && hasIk();
        lastDirtyBones = lastFullUpdate ? Collections.emptySet() : null;
        dirtyBones.clear();
        fullUpdateRequested = false;
        shouldUpdate = false;
        version++;
    }

    /**
     * Checks for pending pose work and raises the update flag when the morph has changed.
     *
     * @return true when the flag was already set or updated morph bones were found
     */
    public boolean checkShouldUpdate() {
        this.shouldUpdate = shouldUpdate || isMorphUpdated();
        return this.shouldUpdate;
    }

    /**
     * Sets the flag consumed by {@link #tick()}. Requesting an update marks the full hierarchy
     * dirty and advances the mutation epoch. Clearing the flag leaves the tracked edits intact.
     *
     * @param shouldUpdate true to request a full evaluation, false to clear the tick flag
     */
    public void setShouldUpdate(boolean shouldUpdate) {
        this.shouldUpdate = shouldUpdate;
        if (shouldUpdate) {
            requestFullUpdate();
        }
    }

    private boolean isRegistered(Bone bone) {
        if (bone == null) return false;
        Map<String, Bone> registered = skeleton.getBoneMap();
        // The public map may also contain a bone under a custom alias.
        return registered.get(bone.getName()) == bone || registered.containsValue(bone);
    }

    private Transform localTransform(Bone bone) {
        return transforms.computeIfAbsent(bone, ignored -> new Transform());
    }

    /**
     * Assign a local by value so changing one bone cannot mutate another bone's authored pose.
     *
     * @param boneName key in this skeleton's bone map
     * @param transform local adjustment to copy, or {@code null} to remove it
     * @return true if the bone was found and marked dirty
     */
    public boolean transform(String boneName, Transform transform) {
        return transform(skeleton.getBoneMap().get(boneName), transform);
    }

    /**
     * Replaces a registered bone's authored local adjustment by value and marks it dirty.
     * Passing {@code null} removes that adjustment, leaving the other pose inputs in effect.
     *
     * @param bone bone registered with this skeleton
     * @param transform local adjustment to copy, or {@code null} to remove it
     * @return true for a registered bone, including when no prior adjustment was present
     */
    public boolean transform(Bone bone, Transform transform) {
        if (!isRegistered(bone)) return false;
        if (transform == null) transforms.remove(bone);
        else localTransform(bone).set(transform);
        markDirty(bone);
        return true;
    }

    /**
     * Post-multiplies the named bone's authored local adjustment by the supplied transform.
     *
     * @param boneName key in this skeleton's bone map
     * @param transform right-hand local transform
     * @return true if the bone was found and marked dirty
     */
    public boolean mulTransform(String boneName, Transform transform) {
        Bone bone = skeleton.getBoneMap().get(boneName);
        if (bone == null) return false;
        localTransform(bone).mul(transform);
        markDirty(bone);
        return true;
    }

    /**
     * Post-multiplies a registered bone's authored local adjustment, starting at identity
     * when the bone has no adjustment yet.
     *
     * @param bone bone registered with this skeleton
     * @param transform right-hand local transform
     * @return true if the bone was registered and marked dirty
     */
    public boolean mulTransform(Bone bone, Transform transform) {
        if (!isRegistered(bone)) return false;
        localTransform(bone).mul(transform);
        markDirty(bone);
        return true;
    }

    /**
     * Translates the named bone along the axes of its current authored local adjustment.
     *
     * @param boneName key in this skeleton's bone map
     * @param offset displacement in those local axes
     * @return true if the bone was found and marked dirty
     */
    public boolean offset(String boneName, Vector3f offset) {
        Bone bone = skeleton.getBoneMap().get(boneName);
        if (bone == null) return false;
        localTransform(bone).translate(offset);
        markDirty(bone);
        return true;
    }

    /**
     * Composes a translation into the registered bone's authored local adjustment.
     *
     * @param bone bone registered with this skeleton
     * @param offset displacement in the adjustment's local axes
     * @return true if the bone was registered and marked dirty
     */
    public boolean offset(Bone bone, Vector3f offset) {
        if (!isRegistered(bone)) return false;
        localTransform(bone).translate(offset);
        markDirty(bone);
        return true;
    }

    /**
     * Post-multiplies the named bone's local adjustment by a rotation.
     *
     * @param boneName key in this skeleton's bone map
     * @param rotation local rotation to append
     * @return true if the bone was found and marked dirty
     */
    public boolean rotate(String boneName, Quaternionf rotation) {
        Bone bone = skeleton.getBoneMap().get(boneName);
        if (bone == null) return false;
        localTransform(bone).mul(rotation);
        markDirty(bone);
        return true;
    }

    /**
     * Post-multiplies the registered bone's local adjustment by a rotation.
     *
     * @param bone bone registered with this skeleton
     * @param rotation local rotation to append
     * @return true if the bone was registered and marked dirty
     */
    public boolean rotate(Bone bone, Quaternionf rotation) {
        if (!isRegistered(bone)) return false;
        localTransform(bone).mul(rotation);
        markDirty(bone);
        return true;
    }

    /**
     * Appends a per-axis scale to the named bone's local adjustment.
     *
     * @param boneName key in this skeleton's bone map
     * @param scale local X, Y and Z scale factors
     * @return true if the bone was found and marked dirty
     */
    public boolean scale(String boneName, Vector3f scale) {
        Bone bone = skeleton.getBoneMap().get(boneName);
        if (bone == null) return false;
        localTransform(bone).scale(scale.x(), scale.y(), scale.z());
        markDirty(bone);
        return true;
    }

    /**
     * Appends a per-axis scale to the registered bone's local adjustment.
     *
     * @param bone bone registered with this skeleton
     * @param scale local X, Y and Z scale factors
     * @return true if the bone was registered and marked dirty
     */
    public boolean scale(Bone bone, Vector3f scale) {
        if (!isRegistered(bone)) return false;
        localTransform(bone).scale(scale.x(), scale.y(), scale.z());
        markDirty(bone);
        return true;
    }

    /**
     * Removes the named bone's authored local adjustment and schedules a pose refresh.
     *
     * @param boneName key in this skeleton's bone map
     * @return true when the bone exists, including when its adjustment was already absent
     */
    public boolean reset(String boneName) {
        Bone bone = skeleton.getBoneMap().get(boneName);
        if (bone == null) return false;
        transforms.remove(bone);
        markDirty(bone);
        return true;
    }

    /**
     * Removes the registered bone's authored local adjustment and marks it dirty.
     *
     * @param bone bone registered with this skeleton
     * @return true when the bone is registered, including when its adjustment was already absent
     */
    public boolean reset(Bone bone) {
        if (!isRegistered(bone)) return false;
        transforms.remove(bone);
        markDirty(bone);
        return true;
    }

    /**
     * Removes all authored per-bone local adjustments while preserving the root and other pose
     * inputs. Existing adjustments cause a full hierarchy refresh to be scheduled.
     *
     * @return true if at least one authored adjustment was removed
     */
    public boolean resetAll() {
        if (transforms.isEmpty()) return false;
        transforms.clear();
        requestFullUpdate();
        return true;
    }

    /**
     * Replaces the skeleton root transform.
     *
     * @param transform parent transform of the root, retained by reference
     */
    public void transformRoot(@NonNull Transform transform) {
        this.transform = transform;
        requestFullUpdate();
    }

    /**
     * Enables floating-origin precision at the current world position by moving the float root
     * translation into a double-precision anchor and rebuilding the hierarchy around the origin.
     */
    public void enableFloatingOrigin() {
        if (floatingOriginEnabled) return;
        Vector3f rootPosition = transform.getPosition();
        worldOrigin.set(rootPosition.x, rootPosition.y, rootPosition.z);
        transform = transform.copy().setPosition(new Vector3f());
        floatingOriginEnabled = true;
        requestFullUpdate();
        updateTransform();
    }

    /**
     * Enables floating-origin precision around an exact external world anchor. The current root
     * transform is treated as origin-relative.
     *
     * @param origin finite world-space anchor for local-coordinate evaluation
     * @throws IllegalArgumentException if any origin component is not finite
     * @throws IllegalStateException if floating origin is already enabled with another anchor
     */
    public void enableFloatingOrigin(@NonNull Vector3dc origin) {
        if (floatingOriginEnabled) {
            if (!worldOrigin.equals(origin, 0.0)) {
                throw new IllegalStateException("floating origin is already enabled");
            }
            return;
        }
        if (!Double.isFinite(origin.x()) || !Double.isFinite(origin.y()) || !Double.isFinite(origin.z())) {
            throw new IllegalArgumentException("floating origin must be finite");
        }
        worldOrigin.set(origin);
        floatingOriginEnabled = true;
        requestFullUpdate();
        updateTransform();
    }

    /**
     * Changes the high-precision anchor while preserving the root's world
     * position. Used when several models join one shared physics scene.
     *
     * @param origin new finite world-space anchor in blocks
     * @throws IllegalArgumentException if a component of the new anchor is not finite
     */
    public void rebaseFloatingOrigin(@NonNull Vector3dc origin) {
        if (!Double.isFinite(origin.x()) || !Double.isFinite(origin.y()) || !Double.isFinite(origin.z())) {
            throw new IllegalArgumentException("floating origin must be finite");
        }
        Vector3f localRoot = transform.getPosition();
        double worldX = (floatingOriginEnabled ? worldOrigin.x : 0.0) + localRoot.x;
        double worldY = (floatingOriginEnabled ? worldOrigin.y : 0.0) + localRoot.y;
        double worldZ = (floatingOriginEnabled ? worldOrigin.z : 0.0) + localRoot.z;
        transform = transform.copy().setPosition(new Vector3f(
                (float) (worldX - origin.x()),
                (float) (worldY - origin.y()),
                (float) (worldZ - origin.z())));
        worldOrigin.set(origin);
        floatingOriginEnabled = true;
        requestFullUpdate();
        updateTransform();
    }

    /**
     * Returns a defensive copy of the high-precision world anchor.
     *
     * @return a new vector containing the world anchor
     */
    public Vector3d getWorldOrigin() {
        return getWorldOrigin(new Vector3d());
    }

    /**
     * Copies the high-precision world anchor into caller-owned storage.
     *
     * @param destination caller-owned vector to fill
     * @return the supplied destination
     */
    public Vector3d getWorldOrigin(Vector3d destination) {
        return destination.set(worldOrigin);
    }

    /**
     * Exact world-space position of the skeleton root.
     *
     * @return a new vector containing the local root translation plus the active world anchor
     */
    public Vector3d getWorldRootPosition() {
        Vector3f local = transform.getPosition();
        return new Vector3d(floatingOriginEnabled ? worldOrigin : new Vector3d())
                .add(local.x, local.y, local.z);
    }

    /**
     * Returns the root transform using the legacy world-space translation.
     * Rotation and scale are unchanged; callers that require exact translation
     * should pair this with {@link #getWorldRootPosition()}.
     *
     * @return a copy with the world-space position stored in its float translation
     */
    public Transform getWorldTransform() {
        Vector3d position = getWorldRootPosition();
        return transform.copy().setPosition(new Vector3f(
                (float) position.x, (float) position.y, (float) position.z));
    }

    /**
     * Replaces the root using a world-space translation.
     *
     * @param worldTransform transform to copy, with a world-space translation
     */
    public void transformRootWorld(@NonNull Transform worldTransform) {
        Transform local = worldTransform.copy();
        if (floatingOriginEnabled) {
            Vector3f position = worldTransform.getPosition();
            local.setPosition(new Vector3f(
                    (float) (position.x - worldOrigin.x),
                    (float) (position.y - worldOrigin.y),
                    (float) (position.z - worldOrigin.z)));
        }
        transformRoot(local);
    }

    /**
     * Changes only the root's exact world-space position.
     *
     * @param position finite world-space position in blocks
     * @throws IllegalArgumentException if any coordinate is not finite
     */
    public void setWorldRootPosition(@NonNull Vector3dc position) {
        if (!Double.isFinite(position.x()) || !Double.isFinite(position.y()) || !Double.isFinite(position.z())) {
            throw new IllegalArgumentException("root position must be finite");
        }
        transform = transform.copy().setPosition(new Vector3f(
                (float) (position.x() - (floatingOriginEnabled ? worldOrigin.x : 0.0)),
                (float) (position.y() - (floatingOriginEnabled ? worldOrigin.y : 0.0)),
                (float) (position.z() - (floatingOriginEnabled ? worldOrigin.z : 0.0))));
        requestFullUpdate();
    }

    /**
     * Subtracts the world origin in double precision before converting to floats.
     * It does not invert the skeleton root rotation or scale.
     *
     * @param x world X in blocks
     * @param y world Y in blocks
     * @param z world Z in blocks
     * @return a new position relative to the world origin
     */
    public Vector3f worldToLocal(double x, double y, double z) {
        return new Vector3f((float) (x - worldOrigin.x),
                (float) (y - worldOrigin.y), (float) (z - worldOrigin.z));
    }

    /**
     * Adds the world origin without applying the skeleton root rotation or scale.
     *
     * @param local origin-relative position in blocks
     * @return a new world position in double precision
     */
    public Vector3d localToWorld(Vector3f local) {
        Objects.requireNonNull(local, "local");
        return new Vector3d(worldOrigin).add(local.x, local.y, local.z);
    }

    /**
     * Post-multiplies the current root transform and schedules a full pose update.
     *
     * @param transform right-hand transform in the current root space
     */
    public void mulTransformRoot(@NonNull Transform transform) {
        this.transform.mul(transform);
        requestFullUpdate();
    }

    /**
     * Translates the root along its current local axes and schedules a full pose update.
     *
     * @param offset displacement in root-local coordinates
     */
    public void offsetRoot(@NonNull Vector3f offset) {
        this.transform.translate(offset);
        requestFullUpdate();
    }

    /**
     * Appends a root-local rotation and schedules a full pose update.
     *
     * @param rotation rotation to compose on the right of the root transform
     */
    public void rotateRoot(@NonNull Quaternionf rotation) {
        this.transform.mul(rotation);
        requestFullUpdate();
    }

    /**
     * Scales the root along its local axes and schedules a full pose update.
     *
     * @param scale local X, Y and Z scale factors
     */
    public void scaleRoot(@NonNull Vector3f scale) {
        this.transform.scale(scale.x(), scale.y(), scale.z());
        requestFullUpdate();
    }

    /**
     * Replaces the local root transform with identity and requests a full update. When floating
     * origin is enabled, the world anchor stays in place.
     */
    public void resetRoot() {
        this.transform = new Transform();
        requestFullUpdate();
    }

    /**
     * Evaluates the pose when its update flag is set. Call {@link #checkShouldUpdate()} first
     * when morph changes also need to raise that flag.
     *
     * @throws IllegalStateException if an evaluation is due and the instance or its mounted IK runtime is closed
     */
    public void tick() {
        if (shouldUpdate) {
            updateTransform();
            shouldUpdate = false;
        }
    }

    /**
     * Checks the bind-pose shortcut used by CPU skinning.
     *
     * @return true when the authored local adjustment map is empty, the root transform is identity
     *         and any mounted IK runtime has only identity corrections
     */
    public boolean isBindPose() {
        // The CPU bridge skips skinning for a bind pose. New IK can deform an otherwise idle instance.
        return transforms.isEmpty() && transform.isIdentity()
                && (ikRuntime == null || ikTransforms.values().stream().allMatch(Transform::isIdentity));
    }

    /**
     * Sets the explicit visibility override for a named bone. The current pose takes precedence
     * while it has its own visibility setting. Use {@link #clearBoneVisibility(String)} to
     * release the explicit override.
     *
     * @param name bone name
     * @param visible whether the bone should be visible when the pose does not override visibility
     * @return true when the bone exists, or false when no bone has that name
     */
    public boolean setBoneVisible(String name, boolean visible) {
        Bone bone = skeleton.getBoneMap().get(name);
        if (bone == null) return false;
        updateBoneVisibility(boneVisibility, bone, visible);
        return true;
    }

    /**
     * Restores the authored visibility when the bone is outside the current pose.
     *
     * @param name key in the bone map
     * @return true if an explicit visibility setting was removed
     */
    public boolean clearBoneVisibility(String name) {
        Bone bone = skeleton.getBoneMap().get(name);
        if (bone == null || !boneVisibility.containsKey(bone)) return false;
        updateBoneVisibility(boneVisibility, bone, null);
        return true;
    }

    /**
     * Applies or releases the visibility channel owned by the current pose.
     *
     * @param name key in the bone map
     * @param visible pose override, or {@code null} to release the pose channel
     */
    public void setPoseBoneVisibility(String name, @Nullable Boolean visible) {
        Bone bone = skeleton.getBoneMap().get(name);
        if (bone != null) updateBoneVisibility(poseBoneVisibility, bone, visible);
    }

    private void updateBoneVisibility(Map<Bone, Boolean> values, Bone bone, @Nullable Boolean visible) {
        boolean previous = localBoneVisible(bone);
        if (visible == null) values.remove(bone);
        else values.put(bone, visible);
        if (previous != localBoneVisible(bone)) renderMeshes = null;
    }

    private boolean localBoneVisible(Bone bone) {
        Boolean posed = poseBoneVisibility.get(bone);
        return posed != null ? posed : boneVisibility.getOrDefault(bone, bone.isVisible());
    }

    /**
     * Returns effective visibility, including the bone's ancestors.
     *
     * @param name key in the bone map
     * @return true if the bone exists and it and all ancestors are visible
     */
    public boolean isBoneVisible(String name) {
        Bone bone = skeleton.getBoneMap().get(name);
        return bone != null && isBoneVisible(bone);
    }

    private boolean isBoneVisible(Bone bone) {
        for (Bone current = bone; current != null; current = current.getParent()) {
            if (!localBoneVisible(current)) return false;
        }
        return true;
    }

    /**
     * The visible faces for this instance, returned as a shared read-only array.
     *
     * @return the current shared array of visible meshes, to be treated as read-only
     */
    public Mesh[] getRenderMeshes() {
        if (boneVisibility.isEmpty() && poseBoneVisibility.isEmpty()) {
            return modelInstance.getModel().getRenderMeshes();
        }
        if (renderMeshes == null) {
            List<Mesh> visible = new ArrayList<>();
            for (Mesh mesh : modelInstance.getModel().getMeshes()) {
                if (mesh.isVisibleForRendering(this::isBoneVisible)) visible.add(mesh);
            }
            renderMeshes = visible.toArray(Mesh[]::new);
        }
        return renderMeshes;
    }

    /**
     * Overrides the enabled state of a bound IK chain and schedules a full pose evaluation.
     *
     * @param boneName effective chain ID, historically the controller bone name
     * @param enabled whether the chain participates in evaluation
     * @return true when the mounted runtime recognizes the chain
     * @throws IllegalStateException if this instance or its mounted IK runtime is closed
     */
    public boolean setIkEnabled(String boneName, boolean enabled) {
        requireIkOpen();
        if (ikRuntime == null || !ikRuntime.setChainEnabled(boneName, enabled)) return false;
        ikEnabled.put(boneName, enabled);
        requestFullUpdate();
        return true;
    }

    /**
     * Drop an explicit IK switch so the chain returns to its default enabled state.
     *
     * @param name effective chain ID
     * @return true if this instance held an explicit switch for that ID
     * @throws IllegalStateException if this instance is closed
     */
    public boolean clearIkEnabled(String name) {
        requireIkOpen();
        if (ikEnabled.remove(name) == null) return false;
        if (ikRuntime != null) ikRuntime.setChainEnabled(name, true);
        requestFullUpdate();
        return true;
    }

    /**
     * Re-enables the chains switched through this instance and clears their explicit switches.
     * Other pose inputs and target overrides are retained.
     *
     * @throws IllegalStateException if this instance is closed
     */
    public void resetIkEnabled() {
        requireIkOpen();
        if (ikEnabled.isEmpty()) return;
        if (ikRuntime != null) ikEnabled.keySet().forEach(name -> ikRuntime.setChainEnabled(name, true));
        ikEnabled.clear();
        requestFullUpdate();
    }

    /**
     * Copies persistent named pose inputs to another rig; missing bones/chains are ignored.
     *
     * @param target destination instance receiving the matching named inputs
     */
    public void copyPoseInputsTo(SkeletonInstance target) {
        Objects.requireNonNull(target);
        transforms.forEach((bone, local) -> target.transform(bone.getName(), local.copy()));
        copyBoneVisibilityTo(target, true);
        ikEnabled.forEach(target::setIkEnabled);
        ikTargets.forEach((name, value) -> target.setIkTarget(name, new Vector3f(value.position()), value.weight()));
        if (ikRuntime != null && target.ikRuntime != null) {
            var snapshot = ikRuntime.snapshot();
            snapshot.chainEnabled().forEach(target::setIkEnabled);
            snapshot.persistentTargets().forEach(target.ikRuntime::setTarget);
            snapshot.persistentChainOverrides().forEach((id, input) -> {
                if (!ikTargets.containsKey(id) && target.ikRuntime.setChainTarget(id,input)) target.ikTargets.remove(id);
            });
            target.requestFullUpdate();
        }
    }

    /**
     * Carries code-owned visibility across a rebind by bone name. Explicit destination overrides
     * take precedence, and pose-owned visibility is refreshed by the next sample.
     *
     * @param target destination instance receiving only previously unset explicit overrides
     */
    public void copyMissingBoneVisibilityTo(SkeletonInstance target) {
        copyBoneVisibilityTo(Objects.requireNonNull(target, "target"), false);
    }

    private void copyBoneVisibilityTo(SkeletonInstance target, boolean overwrite) {
        for (Map.Entry<Bone, Boolean> entry : boneVisibility.entrySet()) {
            Bone targetBone = target.skeleton.getBoneMap().get(entry.getKey().getName());
            if (targetBone != null && (overwrite || !target.boneVisibility.containsKey(targetBone))) {
                target.updateBoneVisibility(target.boneVisibility, targetBone, entry.getValue());
            }
        }
    }

    /**
     * Reads the enabled switch for the given ID. A name without an explicit switch defaults
     * to enabled, so this lookup also returns true for an unknown chain.
     *
     * @param boneName effective chain ID to query
     * @return the stored switch, or true when there is none
     */
    public boolean isIkEnabled(String boneName) {
        return ikRuntime == null ? ikEnabled.getOrDefault(boneName,true) : ikRuntime.isChainEnabled(boneName);
    }

    /**
     * Sets a persistent world-space target for a named IK chain.
     *
     * @param controllerBone effective chain ID
     * @param worldTarget finite world-space position, copied when the chain accepts the target
     * @param weight fraction of the target displacement to apply, from zero to one
     * @return true if the bound chain accepts the target
     * @throws IllegalArgumentException for a recognized chain if the position is non-finite or the weight is outside the finite range [0, 1]
     * @throws NullPointerException for a recognized chain if the position is null
     * @throws IllegalStateException if this instance or its mounted IK runtime is closed
     */
    public boolean setIkTarget(String controllerBone, Vector3f worldTarget, float weight) {
        requireIkOpen();
        if (!hasIkChain(controllerBone)) return false;
        IkTarget input = ikTarget(worldTarget,weight);
        if (ikRuntime != null && !ikRuntime.setChainTarget(controllerBone,runtimePositionTarget(controllerBone,input))) return false;
        ikTargets.put(controllerBone,input);
        requestFullUpdate();
        return true;
    }

    /**
     * Clears persistent position and pose overrides for the ID, both as a chain override and
     * as a shared target. Frame-scoped overrides keep their own lifetime.
     *
     * @param controllerBone effective chain ID or shared target ID to clear
     * @return true if at least one persistent override was removed
     * @throws IllegalStateException if this instance or its mounted IK runtime is closed
     */
    public boolean clearIkTarget(String controllerBone) {
        requireIkOpen();
        boolean removed = ikTargets.remove(controllerBone) != null;
        if (ikRuntime != null) removed |= ikRuntime.clearChainTarget(controllerBone) | ikRuntime.clearTarget(controllerBone);
        if (!removed) return false;
        requestFullUpdate();
        return true;
    }

    /**
     * Clears persistent chain overrides and shared target inputs. Use
     * {@link #clearFrameIkTargets()} to clear inputs scoped to the current frame.
     *
     * @throws IllegalStateException if this instance or its mounted IK runtime is closed
     */
    public void clearIkTargets() {
        requireIkOpen();
        if (ikRuntime != null) {
            boundIkRig.chains().forEach(chain -> ikRuntime.clearChainTarget(chain.id()));
            boundIkRig.definition().targets().forEach(target -> ikRuntime.clearTarget(target.id()));
        }
        if (ikTargets.isEmpty() && ikRuntime == null) return;
        ikTargets.clear();
        requestFullUpdate();
    }

    /**
     * Sets an IK target valid only for the current pose-pipeline evaluation.
     *
     * @param controllerBone effective chain ID
     * @param worldTarget finite world-space position, copied when the chain accepts the target
     * @param weight fraction of the target displacement to apply, from zero to one
     * @return true if the bound chain accepts the target
     * @throws IllegalArgumentException for a recognized chain if the position is non-finite or the weight is outside the finite range [0, 1]
     * @throws NullPointerException for a recognized chain if the position is null
     * @throws IllegalStateException if this instance or its mounted IK runtime is closed
     */
    public boolean setFrameIkTarget(String controllerBone, Vector3f worldTarget, float weight) {
        requireIkOpen();
        if (!hasIkChain(controllerBone)) return false;
        IkTarget input = ikTarget(worldTarget,weight);
        if (ikRuntime != null && !ikRuntime.setFrameChainTarget(controllerBone,runtimePositionTarget(controllerBone,input))) return false;
        frameIkTargets.put(controllerBone,input);
        requestFullUpdate();
        return true;
    }

    /** Called by the model pose pipeline before its BEFORE_IK effectors. */
    public void clearFrameIkTargets() {
        requireIkOpen();
        if (ikRuntime != null) ikRuntime.clearFrameTargets();
        if (frameIkTargets.isEmpty() && ikRuntime == null) return;
        frameIkTargets.clear();
        requestFullUpdate();
    }

    /**
     * Diagnostics distinguish an unreachable/limited target from a satisfied solve.
     *
     * @return read-only legacy results, updated in place after solves
     * @deprecated Use {@link #ikResults()} for the current chain diagnostics.
     */
    @Deprecated
    public Map<String, CalikoIkSolver.SolveResult> ikSolveResults() { return ikSolver.results(); }

    /**
     * Returns the compatibility facade for reading position-based solve diagnostics.
     *
     * @return facade backed by this instance's legacy results
     * @deprecated Use {@link #ikResults()} for the current chain diagnostics.
     */
    @Deprecated
    public CalikoIkSolver getIkSolver() { return ikSolver; }

    /**
     * Constructor-owned runtime; external callers mutate inputs and let the host evaluate its IK stage.
     *
     * @return the runtime owned by this instance, or {@code null} when no rig is mounted
     */
    public IkRuntime ikRuntime() { return ikRuntime; }
    /**
     * Returns the last IK evaluation's diagnostics, keyed by effective chain ID.
     *
     * @return an immutable result map, empty before the first evaluation or without a mounted rig
     */
    public Map<String,IkSolveResult> ikResults() { return ikRuntimeResults(); }
    /**
     * Sets persistent solve-space pose input through {@link #setIkTarget(String, IkTargetInput)}.
     * A chain ID takes precedence over a shared target ID of the same name.
     *
     * @param id effective chain ID or declared target ID
     * @param input position/orientation with the active task components and weights
     * @return true if the rig recognizes the ID and supports the requested input
     * @throws IllegalArgumentException if a recognized ID receives null input or no enabled component with positive weight
     * @throws IllegalStateException if this instance or its mounted IK runtime is closed
     */
    public boolean setIkTargetPose(String id, IkTargetInput input) { return setIkTarget(id,input); }
    /**
     * Sets solve-space pose input for the current frame, using the same routing as
     * {@link #setFrameIkTarget(String, IkTargetInput)}. The next pose-evaluation setup clears it.
     *
     * @param id effective chain ID or declared target ID
     * @param input position/orientation with the active task components and weights
     * @return true if the rig recognizes the ID and supports the requested input
     * @throws IllegalArgumentException if a recognized ID receives null input or no enabled component with positive weight
     * @throws IllegalStateException if this instance or its mounted IK runtime is closed
     */
    public boolean setFrameIkTargetPose(String id, IkTargetInput input) { return setFrameIkTarget(id,input); }

    private void publishLegacySolveResults() {
        legacySolveResults.clear();
        if (boundIkRig == null || ikRuntime == null) return;
        Set<String> names = new HashSet<>();
        for (BoundIkChain chain : boundIkRig.chains()) {
            if (IkCompatibilityProfile.isLegacy(chain.definition())) names.add(chain.id());
        }
        boundIkRig.definition().diamonds().forEach(d -> names.add(d.id()));
        ikRuntime.results().forEach((id,result) -> {
            if (names.contains(id) && result.positionResidualBlocks().isPresent())
                legacySolveResults.put(id,new CalikoIkSolver.SolveResult((float)result.positionResidualBlocks().getAsDouble(),
                        result.status() == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkSolveStatus.SATISFIED));
        });
    }

    /**
     * New rig diagnostics, keyed by effective chain ID; legacy result signatures stay unchanged.
     *
     * @return immutable results of the most recent evaluation, or an empty map before a solve or without a rig
     */
    public Map<String, IkSolveResult> ikRuntimeResults() {
        return ikRuntime == null ? Map.of() : ikRuntime.results();
    }

    /**
     * Position/orientation input in the current solve space, using a target ID or effective chain ID.
     *
     * @param id effective chain ID or declared target ID; a matching chain takes precedence
     * @param input position/orientation with the active task components and weights
     * @return true if the rig recognizes the ID and supports the input
     * @throws IllegalArgumentException if a recognized ID receives null input or no enabled component with positive weight
     * @throws IllegalStateException if this instance or its mounted IK runtime is closed
     */
    public boolean setIkTarget(String id, IkTargetInput input) {
        requireIkOpen();
        if (ikRuntime == null) return false;
        boolean accepted = hasIkChain(id) ? ikRuntime.setChainTarget(id, input) : ikRuntime.setTarget(id, input);
        if (accepted) { ikTargets.remove(id); requestFullUpdate(); }
        return accepted;
    }

    /**
     * Frame input has the same coordinates and is cleared by beginPoseEvaluation.
     *
     * @param id effective chain ID or declared target ID; a matching chain takes precedence
     * @param input position/orientation with the active task components and weights
     * @return true if the rig recognizes the ID and supports the input
     * @throws IllegalArgumentException if a recognized ID receives null input or no enabled component with positive weight
     * @throws IllegalStateException if this instance or its mounted IK runtime is closed
     */
    public boolean setFrameIkTarget(String id, IkTargetInput input) {
        requireIkOpen();
        if (ikRuntime == null) return false;
        boolean accepted = hasIkChain(id) ? ikRuntime.setFrameChainTarget(id, input) : ikRuntime.setFrameTarget(id, input);
        if (accepted) { frameIkTargets.remove(id); requestFullUpdate(); }
        return accepted;
    }

    private boolean hasIk() { return ikRuntime != null; }

    private boolean hasIkChain(String id) {
        return boundIkRig != null && boundIkRig.chain(id).isPresent();
    }

    private void syncRuntimePositionTargets() {
        ikTargets.forEach((id, input) -> ikRuntime.setChainTarget(id, runtimePositionTarget(id, input)));
        frameIkTargets.forEach((id, input) -> ikRuntime.setFrameChainTarget(id, runtimePositionTarget(id, input)));
    }

    private IkTargetInput runtimePositionTarget(String id, IkTarget input) {
        var chain = boundIkRig.chain(id).orElseThrow();
        if (IkCompatibilityProfile.isLegacy(chain.definition()))
            return new IkTargetInput(new IkPose(legacyTargetPosition(chain,input),new Quaternionf()),
                    new IkTaskMask(true,true,true,false,false,false),new IkTaskWeights(1,0));
        Vector3f source = absoluteTransforms.get(chain.targetSource().orElse(chain.effector())).getPosition();
        Vector3f target = new Vector3f(input.position());
        if (floatingOriginEnabled) target.set((float) ((double) target.x - worldOrigin.x),
                (float) ((double) target.y - worldOrigin.y), (float) ((double) target.z - worldOrigin.z));
        return new IkTargetInput(new IkPose(source.lerp(target, input.weight()), new Quaternionf()),
                new IkTaskMask(true, true, true, false, false, false), new IkTaskWeights(1, 0));
    }

    private void requireIkOpen() {
        if (closed) throw new IllegalStateException("skeleton instance is closed");
    }

    /**
     * Closes the instance's IK runtime once and disables subsequent IK operations.
     * This does not detach ragdoll physics; close the owning {@link ModelInstance}
     * to release both resources.
     */
    @Override public void close() {
        if (closed) return;
        closed = true;
        if (ikRuntime != null) ikRuntime.close();
    }

    private class RuntimePose implements IkPoseAccess, IkPoseWriter {
        private final Map<Bone, Transform> base = new IdentityHashMap<>();

        void freezeBase() {
            for (Bone bone : skeleton.getBones()) {
                Transform parent = bone == skeleton.getRoot() ? transform : absoluteTransforms.get(bone.getParent());
                base.computeIfAbsent(bone, ignored -> new Transform())
                        .set(parent.invert()).mul(absoluteTransforms.get(bone));
            }
        }

        public Transform readAbsolute(Bone bone, Transform destination) {
            return destination.set(absoluteTransforms.get(bone));
        }
        public Transform readBaseLocal(Bone bone, Transform destination) { return destination.set(base.get(bone)); }
        public Transform readBindLocal(Bone bone, Transform destination) { return destination.set(bone.getTransform()); }
        public Transform readCorrection(Bone bone, Transform destination) {
            return destination.set(ikTransforms.getOrDefault(bone, IDENTITY_TRANSFORM));
        }
        public void setCorrection(Bone bone, Transform correction) {
            if (!base.containsKey(bone)) throw new IllegalArgumentException("foreign correction bone");
            if (correction == null || !correction.transform().isFinite() || !correction.normal().isFinite())
                throw new IllegalArgumentException("correction must be finite");
            ikTransforms.put(bone, correction.copy());
        }
        public void refreshFrom(Bone driver) { evaluateHierarchyFrom(driver, driver); }
    }

    private final class LegacyRuntimePose extends RuntimePose implements IkLegacyPoseAccess {
        public Transform readLegacyBindMorph(Bone bone,Transform destination) {
            destination.set(bone.getTransform()); getMorphTransform(bone,destination); return destination;
        }
        public Transform readLegacyAuthored(Bone bone,Transform destination) {
            return destination.set(isIkDriven(bone) ? IDENTITY_TRANSFORM : transforms.getOrDefault(bone,IDENTITY_TRANSFORM));
        }
        public Transform readLegacyRootFrame(Transform destination) {
            destination.set(transform).mul(skeleton.getRoot().getTransform());
            getMorphTransform(skeleton.getRoot(),destination); return destination;
        }
    }

    private static boolean hasLegacyProfile(BoundIkRig rig) {
        if (rig == null) return false;
        for (BoundIkChain chain : rig.chains()) {
            if (IkCompatibilityProfile.isLegacy(chain.definition())) return true;
        }
        return false;
    }

    private boolean isLegacyDirection(BoundIkChain chain) {
        String targetId = chain.definition().targetId();
        for (TargetDefinition target : boundIkRig.definition().targets()) {
            if (target.id().equals(targetId)) return target.mode() == TargetMode.LEGACY_DIRECTION;
        }
        return false;
    }

    private Vector3f legacyTargetPosition(BoundIkChain chain, IkTarget override) {
        Bone controller = chain.targetSource().orElseThrow(() ->
                new IllegalStateException("legacy chain has no controller source: " + chain.id()));
        Vector3f target = absoluteTransforms.get(controller).getPosition();
        if (isLegacyDirection(chain) && override == null) {
            Bone base = chain.links().getFirst();
            Vector3f direction = skeleton.getBindingAbsolute(chain.effector()).getPosition()
                    .sub(skeleton.getBindingAbsolute(base).getPosition());
            Quaternionf rotation = absoluteTransforms.get(controller).getRotation()
                    .mul(skeleton.getBindingAbsolute(controller).getRotation().invert());
            rotation.transform(direction);
            float length = absoluteTransforms.get(chain.effector()).getPosition()
                    .distance(absoluteTransforms.get(base).getPosition());
            if (direction.lengthSquared() > 1e-12f) direction.normalize().mul(length);
            return absoluteTransforms.get(base).getPosition().add(direction);
        }
        if (override != null) {
            Vector3f local = new Vector3f(override.position);
            if (floatingOriginEnabled) local.set((float) ((double) local.x - worldOrigin.x),
                    (float) ((double) local.y - worldOrigin.y), (float) ((double) local.z - worldOrigin.z));
            target.lerp(local, override.weight);
        }
        return target;
    }

    private static IkTarget ikTarget(Vector3f target, float weight) {
        Vector3f position = new Vector3f(Objects.requireNonNull(target, "target"));
        if (!position.isFinite() || !Float.isFinite(weight) || weight < 0f || weight > 1f) {
            throw new IllegalArgumentException("IK target must be finite and weight within [0, 1]");
        }
        return new IkTarget(position, weight);
    }

    private void evaluateHierarchy() {
        localEvaluationState.clear();
        updateQueue.clear();
        Bone rootBone = skeleton.getRoot();
        Transform rootAbsolute = reusableAbsolute(rootBone);
        rootAbsolute.set(transform).mul(rootBone.getTransform());
        getMorphTransform(rootBone, rootAbsolute);
        rootAbsolute.mul(evaluatedLocalTransform(rootBone));
        updateQueue.add(rootBone);
        recursiveUpdate();
    }

    private void recursiveUpdate() {
        while (!updateQueue.isEmpty()) {
            Bone bone = updateQueue.poll();
            Transform parentTransform = absoluteTransforms.get(bone);
            Bone[] children = bone.getChildren();
            if (parentTransform == null || children == null) continue;
            for (Bone child : children) {
                if (child == null) continue;
                evaluateChild(child, parentTransform);
                updateQueue.add(child);
            }
        }
    }

    private void evaluateChild(Bone child, Transform parent) {
        composeScratch.set(child.getTransform());
        getMorphTransform(child, composeScratch);
        Transform absolute = reusableAbsolute(child);
        absolute.setProduct(parent, composeScratch).mul(evaluatedLocalTransform(child));
    }

    /** Returns the map-stored absolute instance for a bone, allocating on first use only. */
    private Transform reusableAbsolute(Bone bone) {
        Transform existing = absoluteTransforms.get(bone);
        if (existing == null) {
            existing = new Transform();
            absoluteTransforms.put(bone, existing);
        }
        return existing;
    }

    /** Returns the map-stored evaluated-local instance for a bone, allocating on first use only. */
    private Transform reusableEvaluated(Bone bone) {
        Transform existing = evaluatedTransforms.get(bone);
        if (existing == null) {
            existing = new Transform();
            evaluatedTransforms.put(bone, existing);
        }
        return existing;
    }

    /**
     * Composes the local pose of a bone (authored local + grant/fixed-axis +
     * IK correction + physics override) into its stored evaluated slot.
     * Callers must treat the returned instance as read-only — it aliases the
     * {@link #evaluatedTransforms} entry.
     */
    private Transform evaluatedLocalTransform(Bone bone) {
        Transform result = reusableEvaluated(bone);
        boolean constrained = !skeleton.getDynamics().poseConstraints().isEmpty();
        if (constrained) {
            Boolean state = localEvaluationState.get(bone);
            if (Boolean.TRUE.equals(state)) return result;
            if (Boolean.FALSE.equals(state)) throw new IllegalStateException("cyclic transform inheritance");
            localEvaluationState.put(bone, false);
        }
        Transform authored = transforms.get(bone);
        // A rig can delegate authored local pose control to an enabled IK chain.
        result.set(isIkDriven(bone) ? IDENTITY_TRANSFORM
                : (authored == null ? IDENTITY_TRANSFORM : authored));
        BonePoseConstraint constraint = skeleton.getDynamics().poseConstraints().get(bone);
        if (constraint != null) {
            applyInheritance(result, constraint.inheritance());
            if (constraint.hasFixedAxis()) applyFixedAxis(result, constraint);
        }
        Transform ik = ikTransforms.get(bone);
        if (ik != null) result.mul(ik);
        Transform physics = physicsTransforms.get(bone);
        if (physics != null) result.set(physics);
        if (constrained) localEvaluationState.put(bone, true);
        return result;
    }

    /**
     * Whether this bone is a link of at least one IK controller whose IK is
     * currently enabled. Chain membership comes from the shared reverse mapping; the
     * enable check is a per-frame map lookup (IK enable defaults to true).
     * Chains may opt into this authored-pose replacement behavior.
     */
    private boolean isIkDriven(Bone bone) {
        if (boundIkRig != null) for (var chain : boundIkRig.chains()) {
            if (chain.definition().posePolicy() == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.PosePolicy.LEGACY_REPLACE_LOCAL
                    && chain.links().contains(bone) && isIkEnabled(chain.id())) return true;
        }
        return false;
    }

    /**
     * Removes the last simulated pose so animation and IK can be evaluated as
     * the kinematic target for the next physics step.
     */
    public void clearPhysicsTransforms() {
        if (physicsTransforms.isEmpty()) return;
        physicsTransforms.clear();
        requestFullUpdate();
    }

    /**
     * Computes the current world transform of a skeleton anchor, following the
     * same linear-blend rule as skinned vertices: the anchor's authored
     * transform is deformed by the weighted bind-to-current deltas of its
     * bound bones. Returns {@code null} when no anchor of that name exists or
     * none of its bones have been evaluated yet.
     * @param anchorName exact authored anchor name
     * @return a new world-space transform, or {@code null} if the name is unknown or none
     *         of the bound bones has both a bind transform and an evaluated pose
     */
    @Nullable
    public Transform anchorTransform(String anchorName) {
        Matrix4f blended = anchorMatrix(anchorName);
        if (blended == null) return null;
        if (floatingOriginEnabled) {
            blended.setTranslation((float) (worldOrigin.x + blended.m30()),
                    (float) (worldOrigin.y + blended.m31()), (float) (worldOrigin.z + blended.m32()));
        }
        return new Transform().set(blended);
    }

    /**
     * Evaluated anchor relative to a double world origin, suitable for camera-relative rendering.
     * @param anchorName exact authored anchor name
     * @param origin finite world-space point to use as the translation origin
     * @return a new origin-relative transform with the evaluated orientation and scale, or
     *         {@code null} if the name is unknown or none of the bound bones is ready
     */
    @Nullable
    public Transform anchorTransformRelative(String anchorName, Vector3d origin) {
        Objects.requireNonNull(origin, "origin");
        if (!Double.isFinite(origin.x) || !Double.isFinite(origin.y) || !Double.isFinite(origin.z))
            throw new IllegalArgumentException("Origin must be finite");
        Matrix4f blended = anchorMatrix(anchorName);
        if (blended == null) return null;
        blended.setTranslation((float) ((floatingOriginEnabled ? worldOrigin.x - origin.x : -origin.x) + blended.m30()),
                (float) ((floatingOriginEnabled ? worldOrigin.y - origin.y : -origin.y) + blended.m31()),
                (float) ((floatingOriginEnabled ? worldOrigin.z - origin.z : -origin.z) + blended.m32()));
        return new Transform().set(blended);
    }

    @Nullable
    private Matrix4f anchorMatrix(String anchorName) {
        Anchor anchor = skeleton.getAnchor(anchorName);
        if (anchor == null) return null;
        Pair<Bone, Float>[] weights = anchor.getBinding().getWeights();
        // Weighted matrix blend accumulated component-wise — no per-bone
        // matrix allocations on the hot path.
        float m00 = 0f, m01 = 0f, m02 = 0f, m03 = 0f;
        float m10 = 0f, m11 = 0f, m12 = 0f, m13 = 0f;
        float m20 = 0f, m21 = 0f, m22 = 0f, m23 = 0f;
        float m30 = 0f, m31 = 0f, m32 = 0f, m33 = 0f;
        boolean blendedAnyBone = false;
        for (Pair<Bone, Float> weight : weights) {
            Bone bone = weight.getFirst();
            Transform absolute = absoluteTransforms.get(bone);
            Pair<Transform, Transform> binding = skeleton.getBoneTransforms().get(bone);
            if (absolute == null || binding == null) continue;
            // Column-vector convention: current * inverse-bind, matching production vertex skinning.
            Matrix4f delta = anchorDeltaScratch.set(absolute.transform())
                    .mul(binding.getSecond().transform());
            float w = weight.getSecond();
            m00 += w * delta.m00(); m01 += w * delta.m01(); m02 += w * delta.m02(); m03 += w * delta.m03();
            m10 += w * delta.m10(); m11 += w * delta.m11(); m12 += w * delta.m12(); m13 += w * delta.m13();
            m20 += w * delta.m20(); m21 += w * delta.m21(); m22 += w * delta.m22(); m23 += w * delta.m23();
            m30 += w * delta.m30(); m31 += w * delta.m31(); m32 += w * delta.m32(); m33 += w * delta.m33();
            blendedAnyBone = true;
        }
        if (!blendedAnyBone) return null;
        Matrix4f blended = anchorBlendScratch.set(m00, m01, m02, m03,
                m10, m11, m12, m13, m20, m21, m22, m23, m30, m31, m32, m33);
        blended.mul(anchor.getTransform().transform());
        return blended;
    }

    /**
     * Applies a complete set of physics-produced local bone transforms.
     *
     * @param pose replacement per-bone locals; transforms for known bones are copied
     */
    public void applyPhysicsTransforms(Map<Bone, Transform> pose) {
        physicsTransforms.clear();
        pose.forEach((bone, value) -> {
            if (skeleton.getBoneTransforms().containsKey(bone)) {
                physicsTransforms.put(bone, value.copy());
            }
        });
        requestFullUpdate();
    }

    private void applyInheritance(Transform result, TransformInheritance inherit) {
        if (inherit == null) return;
        Bone source = inherit.source();
        Transform sourceTransform = evaluatedLocalTransform(source);
        float weight = inherit.weight();
        if (inherit.translation()) {
            Vector3f position = grantPositionScratch.set(sourceTransform.transform().m30(),
                    sourceTransform.transform().m31(), sourceTransform.transform().m32());
            result.translateWorld(position.mul(weight));
        }
        if (inherit.rotation()) {
            result.mul(grantSlerpScratch.identity().slerp(sourceTransform.getRotation(), weight));
        }
    }

    private void applyFixedAxis(Transform result, BonePoseConstraint constraint) {
        Vector3f axis = constraint.fixedAxis(fixedAxisDirScratch);
        Quaternionf rotation = fixedAxisRotScratch.setFromUnnormalized(result.transform()).normalize();
        Vector3f vector = fixedAxisVecScratch.set(rotation.x, rotation.y, rotation.z);
        float projection = vector.dot(axis);
        Quaternionf twist = fixedAxisTwistScratch.set(axis.x * projection, axis.y * projection,
                axis.z * projection, rotation.w);
        if (twist.lengthSquared() < 1e-12f) twist.identity();
        else twist.normalize();
        Matrix4f matrix = fixedAxisMatrixScratch.translationRotateScale(
                result.transform().getTranslation(fixedAxisPosScratch), twist,
                result.transform().getScale(fixedAxisScaleScratch));
        result.set(matrix);
    }

    private void evaluateHierarchyFrom(Bone root, Bone requiredDescendant) {
        // IK corrections may affect inheritance in another branch. Rebuild those dependent absolutes too.
        if (!skeleton.getDynamics().poseConstraints().isEmpty()) {
            evaluateHierarchy();
            return;
        }
        localEvaluationState.clear();
        if (!isAncestorOf(root, requiredDescendant)) {
            evaluateHierarchy();
            return;
        }
        Bone parent = root.getParent();
        if (parent == null) {
            evaluateHierarchy();
            return;
        }
        Transform parentAbsolute = absoluteTransforms.get(parent);
        if (parentAbsolute == null) {
            evaluateHierarchy();
            return;
        }

        updateQueue.clear();
        evaluateChild(root, parentAbsolute);
        updateQueue.add(root);
        recursiveUpdate();
    }

    private static boolean isAncestorOf(Bone ancestor, Bone bone) {
        for (Bone current = bone; current != null; current = current.getParent()) {
            if (current == ancestor) return true;
        }
        return false;
    }

    private record IkTarget(Vector3f position, float weight) {
        private IkTarget {
            position = new Vector3f(position);
        }
    }

    private void markDirty(Bone bone) {
        dirtyBones.add(bone);
        shouldUpdate = true;
        mutationEpoch++;
    }

    private void requestFullUpdate() {
        shouldUpdate = true;
        fullUpdateRequested = true;
        dirtyBones.clear();
        mutationEpoch++;
    }

    /**
     * Checks the morph's pending bone-change set without consuming it.
     *
     * @return true when the most recent morph updates still contain bones to propagate
     */
    public boolean isMorphUpdated() {
        return !modelInstance.getMorph().getLastUpdatedBones().isEmpty();
    }

    /**
     * Visit the evaluated bones needed to bring one consumer up to date, including descendants.
     * This synchronous visitor avoids copying a snapshot. Do not mutate the pose from the callback.
     *
     * @param previousVersion pose version last consumed by the visitor
     * @param visitor receives each affected bone, or all bones after a full or missed update
     */
    public void forEachChangedBone(long previousVersion, Consumer<Bone> visitor) {
        if (previousVersion == version) return;
        if (previousVersion + 1 == version && !lastFullUpdate) {
            affectedBones.forEach(visitor);
            return;
        }
        // A consumer that missed a pose cannot use the most recent delta alone.
        for (Bone bone : skeleton.getBones()) visitor.accept(bone);
    }

    /**
     * A retained snapshot stays valid across later ticks.
     *
     * @return the last partial update's affected bones, or an empty set for a full update
     */
    public Set<Bone> getLastDirtyBones() {
        if (lastDirtyBones == null) lastDirtyBones = Set.copyOf(affectedBones);
        return lastDirtyBones;
    }

    private boolean collectUpdatedBones() {
        BitSet morphBones = modelInstance.getMorph().getLastUpdatedBones();
        Bone[] bones = skeleton.getBones();
        for (int i = morphBones.nextSetBit(0); i >= 0; i = morphBones.nextSetBit(i + 1)) {
            dirtyBones.add(bones[i]);
        }
        morphBones.clear();
        affectedBones.clear();
        // IK, grants and physics can change a different branch. Untracked/manual
        // updates also retain the original conservative whole-pose behaviour.
        if (fullUpdateRequested || dirtyBones.isEmpty() || dirtyBones.contains(skeleton.getRoot())
                || !skeleton.getDynamics().poseConstraints().isEmpty()
                || hasIk() || !ikTransforms.isEmpty()
                || !physicsTransforms.isEmpty()) return false;

        updateQueue.clear();
        for (Bone bone : dirtyBones) {
            if (!absoluteTransforms.containsKey(bone.getParent())) return false;
            if (affectedBones.add(bone)) updateQueue.add(bone);
        }
        while (!updateQueue.isEmpty()) {
            Bone[] children = updateQueue.remove().getChildren();
            if (children == null) continue;
            for (Bone child : children) {
                if (child != null && affectedBones.add(child)) updateQueue.add(child);
            }
        }
        return true;
    }

    /**
     * Replaces the destination's contents with one context per vertex binding influence,
     * in binding order. Contexts borrow bind and pose transforms; copy the transforms before
     * retaining a snapshot across evaluations.
     *
     * @param contexts mutable destination list, cleared even for an unweighted vertex
     * @param vertex vertex whose binding refers to bones of this skeleton
     */
    public void collectBoneContexts(List<BoneContext> contexts, Vertex vertex) {
        contexts.clear();
        for (Pair<Bone, Float> weight : vertex.getBinding().getWeights()) {
            Bone bone = weight.getFirst();
            float w = weight.getSecond();
            Transform transform = transforms.get(bone);
            if (transform == null) transform = new Transform();
            Transform absTransform = absoluteTransforms.get(bone);
            Pair<Transform, Transform> pair = skeleton.getBoneTransforms().get(bone);
            contexts.add(new BoneContext<>(bone, w, bone.getBoneData(), transform,
                    pair.getFirst(), absTransform, pair.getSecond()));
        }
    }

    /**
     * Compatibility overload for bridge callers.
     *
     * @param model model whose vertex bindings use this skeleton
     * @param bridge bridge supplying the per-vertex binding functions
     * @return newly built map from input vertices to skinning results
     */
    public HashMap<Vertex, Vertex> getVertexTransforms(Model model, Bridge<?> bridge) {
        return getVertexTransforms(model, (ModelGeometryAdapter) bridge);
    }

    /**
     * Skins the model's vertices with the functions selected by the geometry adapter. Each
     * function receives the vertex and its bone contexts; vertices without a function are omitted.
     *
     * @param model model whose vertex bindings use this skeleton
     * @param adapter selects the skinning function for each vertex
     * @return a new map from each input vertex with a selected function to that function's result
     */
    public HashMap<Vertex, Vertex> getVertexTransforms(Model model, ModelGeometryAdapter adapter) {
        HashMap<Vertex, Vertex> vertexTransforms = new HashMap<>();
        List<BoneContext> contexts = new ArrayList<>();
        for (Vertex vertex : model.getVertices()) {
            BoneBindingFunc func = adapter.getBoneBindingFunc(model, this, vertex);
            if (func == null) continue;
            collectBoneContexts(contexts, vertex);
            Vertex result = func.apply(vertex, contexts);
            vertexTransforms.put(vertex, result);
        }
        return vertexTransforms;
    }
}

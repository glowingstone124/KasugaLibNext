package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler.AnchorModule;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler.IkModule;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler.ModelTickLoopModule;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler.SkeletonPhysicsModule;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler.SkeletonApplyModule;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import lombok.Getter;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Orders procedural evaluation for one {@link ModelInstance}. A new loop installs apply, IK, physics
 * and anchor stages in that order. Register input work with {@link #addPreIk}, pose observers with
 * {@link #addPostIk} or {@link #addPostPhysics}, and change the pipeline between evaluations.
 * Shared-world physics uses {@link #tickSharedPhysics} to coordinate the same named physics slot across
 * several instances.
 */
public class ModelTickLoop {
    /**
     * Built-in stage that applies pending root and bone transforms after pre-IK input modules.
     */
    public static final String SLOT_APPLY = "lattice:apply";
    /**
     * Built-in stage for evaluating the animation hierarchy and inverse-kinematics targets.
     */
    public static final String SLOT_IK = "lattice:ik";
    /**
     * Built-in physics stage; it submits work before a shared-world solve and commits its result
     * afterward.
     */
    public static final String SLOT_PHYSICS = "lattice:physics";
    /**
     * Built-in stage that updates anchor transforms from the final pose. It is last in a newly
     * constructed loop.
     */
    public static final String SLOT_ANCHOR = "lattice:anchor";

    private static final int BUILTIN_MODULE_COUNT = 4;

    @Getter
    private final TickLoopPipeline<ModelTickLoopModule> pipeline = new TickLoopPipeline<>();
    @Getter
    private final ModelInstance instance;
    /**
     * Per-node transforms passed through the tick pipeline. Slot {@code 0} is
     * the model/skeleton root transform; slot {@code i + 1} belongs to
     * {@code Skeleton.getBones()[i]}.
     */
    @Getter
    private final PendingTransform[] transforms;
    private Transform[] appliedLocals;

    /**
     * Resets the loop’s reusable local transform for this slot to identity, then applies the limited
     * pending transform to it. A subsequent call for the same slot overwrites the same output object;
     * different slots have distinct outputs.
     *
     * @param slot zero-based pending-transform index
     * @param pending input translation, rotation and scale
     * @param limitation component limits for this node
     * @return the loop-owned mutable transform for the slot
     * @throws IndexOutOfBoundsException if the slot lies outside the transform array
     */
    public Transform processSlot(int slot, PendingTransform pending, TransformLimitation limitation) {
        if (appliedLocals == null) appliedLocals = new Transform[transforms.length];
        Transform local = appliedLocals[slot];
        if (local == null) appliedLocals[slot] = local = new Transform();
        return pending.process(local.setIdentity(), limitation);
    }

    /** Set by the typed helpers; direct {@link #getPipeline()} mutations are detected via size. */
    private boolean proceduralModulesAttached;
    private boolean evaluating;
    private boolean sharedPhysics;

    /**
     * Creates a loop with a fresh pending transform for the root and each bone, and installs the four
     * built-in stages.
     *
     * @param instance model instance evaluated by the loop
     * @throws NullPointerException if the instance is null
     */
    public ModelTickLoop(ModelInstance instance) {
        this(instance, createTransforms(instance));
    }

    /**
     * Creates a loop over the supplied array and its entries, which remain shared with the caller.
     * Installs the four built-in stages.
     *
     * @param instance model instance evaluated by the loop
     * @param transforms mutable pending slots: root at index zero, then bones in skeleton-array order
     * @throws NullPointerException if the instance or array is null
     * @throws IllegalArgumentException if the length differs from one plus the bone count or any slot
     *     is null
     */
    public ModelTickLoop(ModelInstance instance, PendingTransform[] transforms) {
        this.instance = Objects.requireNonNull(instance, "instance");
        this.transforms = validateTransforms(instance, transforms);
        installDefaults();
    }

    private void installDefaults() {
        this.pipeline.addLast(SLOT_APPLY, new SkeletonApplyModule());
        this.pipeline.addLast(SLOT_IK, new IkModule());
        this.pipeline.addLast(SLOT_PHYSICS, new SkeletonPhysicsModule());
        this.pipeline.addLast(SLOT_ANCHOR, new AnchorModule());
    }

    /**
     * Looks up the model being evaluated through this loop’s instance.
     *
     * @return the model associated with the instance
     */
    public Model getModel() {
        return instance.getModel();
    }

    /**
     * Inserts a stage immediately before the apply slot so it can write pending inputs before IK.
     * Repeated registrations with different ids at this insertion point run in registration order.
     *
     * @param id unique registration id
     * @param module stage to run at the insertion point
     * @throws IllegalArgumentException if the anchor slot is missing or the id is already registered
     */
    public void addPreIk(String id, ModelTickLoopModule module) {
        this.proceduralModulesAttached = true;
        this.pipeline.addBefore(SLOT_APPLY, id, module);
    }

    /**
     * Inserts a stage immediately after IK. Among successive registrations at this insertion point, the
     * most recently added stage runs first.
     *
     * @param id unique registration id
     * @param module stage to run at the insertion point
     * @throws IllegalArgumentException if the anchor slot is missing or the id is already registered
     */
    public void addPostIk(String id, ModelTickLoopModule module) {
        this.proceduralModulesAttached = true;
        this.pipeline.addAfter(SLOT_IK, id, module);
    }

    /**
     * Inserts a stage immediately before the anchor slot to observe or adjust the physics result.
     * Successive registrations at this point run in registration order.
     *
     * @param id unique registration id
     * @param module stage to run at the insertion point
     * @throws IllegalArgumentException if the anchor slot is missing or the id is already registered
     */
    public void addPostPhysics(String id, ModelTickLoopModule module) {
        this.proceduralModulesAttached = true;
        this.pipeline.addBefore(SLOT_ANCHOR, id, module);
    }

    /**
     * Looks up a stage by id and checks its runtime type.
     *
     * @param <M> requested stage type
     * @param id built-in slot or user registration id
     * @param type class of the requested stage
     * @return the stage, or null for an absent id
     * @throws IllegalStateException if the stage is present but not an instance of the requested type
     */
    public <M extends ModelTickLoopModule> M module(String id, Class<M> type) {
        return this.pipeline.get(id, type);
    }

    /**
     * Provides a conservative signal for scheduling procedural work. Calling a typed add helper sets a
     * sticky flag, even if insertion fails or the module is later removed. Direct pipeline edits are
     * detected here by a change from the four-slot count.
     *
     * @return true if the sticky flag is set or the current slot count differs from four
     */
    public boolean hasProceduralModules() {
        return this.proceduralModulesAttached || this.pipeline.size() != BUILTIN_MODULE_COUNT;
    }

    /**
     * Evaluates the full pipeline using its stored pending array, under the same relaxation and reentry
     * rules as {@link #tickWithTransforms}.
     *
     * @param deltaTime elapsed frame time in seconds
     * @throws IllegalStateException if the instance is closed, evaluation reenters the loop, or
     *     enabled shared physics requires a scene step
     */
    public void tick(float deltaTime) {
        this.tickWithTransforms(this.transforms, deltaTime);
    }

    /**
     * Reports whether a guarded standalone, target-only or shared evaluation is in progress.
     *
     * @return true between the start of guarded evaluation and its cleanup
     */
    public boolean isEvaluating() { return evaluating; }
    /**
     * Reports whether the loop is participating in a shared-world evaluation barrier.
     *
     * @return true while the shared batch is processing this loop
     */
    public boolean isSharedPhysics() { return sharedPhysics; }

    /**
     * Invokes the fixed-step hook of every stage in pipeline order. Use this inside an active
     * evaluation to run controllers for one physics substep without repeating ordinary animation and IK
     * ticks.
     *
     * @throws IllegalStateException if called outside a guarded evaluation
     */
    public void beforePhysicsStep() {
        if (!evaluating) throw new IllegalStateException("fixed steps require an evaluating model pipeline");
        for (var module : pipeline.list()) module.beforePhysicsStep(getModel(), this);
    }

    /**
     * Evaluates each registered stage with the supplied pending array; the loop retains its original
     * array for later {@link #tick} calls. With relaxation enabled, a nonpositive or nonfinite delta
     * returns without running stages; valid shared-world relaxation must instead be advanced by its
     * scene. Without enabled relaxation, the delta is forwarded to the stages.
     *
     * @param transforms mutable pending slots: root at index zero, then bones in skeleton-array order
     * @param deltaTime elapsed frame time in seconds
     * @throws NullPointerException if the array is null
     * @throws IllegalArgumentException if the length differs from one plus the bone count or any slot
     *     is null
     * @throws IllegalStateException if a guarded evaluation would reenter the loop, the instance is
     *     closed, or enabled shared physics requires a scene step
     */
    public void tickWithTransforms(PendingTransform[] transforms, float deltaTime) {
        validateTransforms(instance, transforms);
        var relaxation = instance.getSkeletonInstance().getRelaxation();
        if (relaxation != null && relaxation.enabled()) {
            if (!(deltaTime > 0f) || !Float.isFinite(deltaTime)) return;
            if (relaxation.physicsScene() != null) {
                throw new IllegalStateException("shared skeletons must be advanced through their scene");
            }
        }
        beginEvaluation();
        try {
            Model model = instance.getModel();
            for (var module : pipeline.list()) module.tick(model, transforms, this, deltaTime);
        } finally {
            evaluating = false;
        }
    }

    /**
     * Begins a guarded pose evaluation and runs the current pipeline from its first stage through the
     * IK slot, inclusive, using the stored pending array and zero delta. This includes any custom
     * stages inserted before IK.
     *
     * @throws IllegalStateException if the IK slot is absent, the instance is closed or evaluation is
     *     already in progress
     */
    public void evaluateTarget() {
        beginEvaluation();
        try {
            int ik = requiredSlot(SLOT_IK);
            runRange(0, ik + 1, 0f);
        } finally {
            evaluating = false;
        }
    }

    private void beginEvaluation() {
        instance.requireOpen();
        if (evaluating) throw new IllegalStateException("model pipeline cannot evaluate recursively");
        evaluating = true;
        try {
            instance.getSkeletonInstance().beginPoseEvaluation();
        } catch (RuntimeException | Error failure) {
            evaluating = false;
            throw failure;
        }
    }

    /**
     * Advances an ordered batch around one shared-world solve. For a positive finite delta the method
     * begins every loop, ticks all prefixes through their physics slots, invokes the world solver once,
     * calls the physics-slot commit hook for every loop, then ticks their suffixes. An empty batch
     * still invokes the solver once. Evaluation and shared flags on started loops are released even if
     * a stage or solver throws.
     *
     * @param participants ordered loops with distinct identities, each with its physics slot
     * @param deltaTime elapsed frame time in seconds
     * @param solveWorld callback that advances the shared world after all participants have submitted
     * @throws NullPointerException if the solver is null, or a positive finite step receives a null
     *     list or element
     * @throws IllegalArgumentException if a loop is repeated in a positive finite batch
     * @throws IllegalStateException if a required physics slot is absent, an instance is closed or a
     *     loop is already evaluating
     */
    public static void tickSharedPhysics(List<ModelTickLoop> participants, float deltaTime, Runnable solveWorld) {
        Objects.requireNonNull(solveWorld, "solveWorld");
        if (!(deltaTime > 0f) || !Float.isFinite(deltaTime)) return;
        List<ModelTickLoop> loops = List.copyOf(participants);
        var unique = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<ModelTickLoop, Boolean>());
        for (ModelTickLoop loop : loops) {
            if (!unique.add(loop)) throw new IllegalArgumentException("duplicate model in physics batch");
            loop.requiredSlot(SLOT_PHYSICS);
            if (loop.evaluating) throw new IllegalStateException("model pipeline cannot evaluate recursively");
        }
        java.util.ArrayList<ModelTickLoop> started = new java.util.ArrayList<>();
        try {
            for (ModelTickLoop loop : loops) {
                loop.sharedPhysics = true;
                started.add(loop);
                loop.beginEvaluation();
            }
            for (ModelTickLoop loop : loops) {
                loop.runRange(0, loop.requiredSlot(SLOT_PHYSICS) + 1, deltaTime);
            }
            solveWorld.run();
            for (ModelTickLoop loop : loops) {
                loop.pipeline.get(SLOT_PHYSICS, ModelTickLoopModule.class)
                        .afterSharedPhysics(loop.getModel(), loop.transforms, loop, deltaTime);
            }
            for (ModelTickLoop loop : loops) loop.tickAfterSharedPhysics(deltaTime);
        } finally {
            for (ModelTickLoop loop : started) {
                loop.evaluating = false;
                loop.sharedPhysics = false;
            }
        }
    }

    /**
     * Legacy prefix helper: starts a new skeleton pose evaluation, then ticks the stored slots strictly
     * before physics. This helper does not establish the guarded shared-evaluation state. Use {@link
     * #tickSharedPhysics} to sequence an entire scene.
     *
     * @param deltaTime elapsed frame time in seconds
     * @throws IllegalStateException if the physics slot is absent
     */
    public void tickBeforeSharedPhysics(float deltaTime) {
        instance.getSkeletonInstance().beginPoseEvaluation();
        runRange(0, requiredSlot(SLOT_PHYSICS), deltaTime);
    }

    /**
     * Ticks the stored stages strictly after the physics slot. The shared-world path calls it after
     * every participant has committed its physics result.
     *
     * @param deltaTime elapsed frame time in seconds
     * @throws IllegalStateException if the physics slot is absent
     */
    public void tickAfterSharedPhysics(float deltaTime) {
        runRange(requiredSlot(SLOT_PHYSICS) + 1, pipeline.size(), deltaTime);
    }

    private int requiredSlot(String slot) {
        int index = pipeline.ids().indexOf(slot);
        if (index < 0) throw new IllegalStateException("standard pipeline requires slot " + slot);
        return index;
    }

    private void runRange(int start, int end, float deltaTime) {
        List<ModelTickLoopModule> modules = pipeline.list();
        for (int index = start; index < end; index++) {
            modules.get(index).tick(getModel(), transforms, this, deltaTime);
        }
    }

    /**
     * Returns the root input in the stored pending array.
     *
     * @return live mutable slot at index zero
     */
    public PendingTransform rootTransform() {
        return transforms[0];
    }

    /**
     * Returns a bone’s pending input by its zero-based index in the model skeleton.
     *
     * @param boneIndex index in the skeleton’s bone array
     * @return live mutable slot at index {@code boneIndex + 1}
     * @throws IndexOutOfBoundsException if the bone index is outside the skeleton
     */
    public PendingTransform boneTransform(int boneIndex) {
        Bone[] bones = instance.getModel().getSkeleton().getBones();
        if (boneIndex < 0 || boneIndex >= bones.length) {
            throw new IndexOutOfBoundsException("boneIndex=" + boneIndex + ", boneCount=" + bones.length);
        }
        return transforms[boneIndex + 1];
    }

    /**
     * Resolves a bone by both its indexed position and its object identity in the owning skeleton.
     *
     * @param bone bone belonging to this model
     * @return its live mutable pending slot
     * @throws NullPointerException if the bone is null
     * @throws IllegalArgumentException if the indexed entry is not this bone
     */
    public PendingTransform boneTransform(Bone bone) {
        Objects.requireNonNull(bone, "bone");
        Bone[] bones = instance.getModel().getSkeleton().getBones();
        int index = bone.getIndex();
        if (index < 0 || index >= bones.length || bones[index] != bone) {
            throw new IllegalArgumentException("bone does not belong to this model skeleton: " + bone.getName());
        }
        return transforms[index + 1];
    }

    /**
     * Invokes each registered stage’s cleanup in pipeline order. Runtime failures are collected while
     * remaining stages are visited, with distinct later failures suppressed on the first. The module
     * list itself stays installed.
     *
     * @throws RuntimeException if a stage reports a runtime cleanup failure
     */
    public void destroy() {
        Model model = instance.getModel();
        RuntimeException failure = null;
        for (var h : this.pipeline.list()) {
            try { h.destroy(model); }
            catch (RuntimeException cleanup) {
                if (failure == null) failure = cleanup;
                else if (cleanup != failure) failure.addSuppressed(cleanup);
            }
        }
        if (failure != null) throw failure;
    }

    private static PendingTransform[] createTransforms(ModelInstance instance) {
        Objects.requireNonNull(instance, "instance");
        int size = instance.getModel().getSkeleton().getBones().length + 1;
        PendingTransform[] transforms = new PendingTransform[size];
        Arrays.setAll(transforms, ignored -> new PendingTransform());
        return transforms;
    }

    private static PendingTransform[] validateTransforms(ModelInstance instance, PendingTransform[] transforms) {
        Objects.requireNonNull(transforms, "transforms");
        int expected = instance.getModel().getSkeleton().getBones().length + 1;
        if (transforms.length != expected) {
            throw new IllegalArgumentException(
                    "expected " + expected + " pending transforms (root + " + (expected - 1)
                            + " bones), got " + transforms.length);
        }
        for (int i = 0; i < transforms.length; i++) {
            if (transforms[i] == null) {
                throw new IllegalArgumentException("pending transform slot " + i + " is null");
            }
        }
        return transforms;
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic;

import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.MorphInstance;
import cn.kycraft.lattice.rendering.models.uml.framework.schedule.AnimationLod;
import cn.kycraft.lattice.rendering.models.uml.backend.DepthBias;
import cn.kycraft.lattice.rendering.models.uml.backend.ModelLightingMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.MorphResult;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.AnimationRenderPort;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RenderSampleContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.SkeletonRagdoll;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.ModelPhysicsScene;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.ModelTickLoop;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.handler.AnchorModule;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelInstanceData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSetInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Sprite;
import cn.kycraft.lattice.rendering.models.uml.structure.material.SpriteSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.animators.MaterialAnimation;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.SkeletonInstanceData;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.BitSet;
import java.util.Map;
import java.util.Objects;

/**
 * Mutable runtime instance of an immutable {@link Model}.
 *
 * <p>A {@code ModelInstance} owns per-instance skeleton pose, material state, morph weights,
 * physics/IK scheduling and animation drivers. The source {@link Model} is shared and read-only;
 * everything that changes per entity, block entity, item or display belongs here. Logical ticks
 * advance state, while render sampling interpolates without advancing time.</p>
 *
 * <pre>{@code
 * ModelInstance instance = new ModelInstance(model, rootTransform, null, null,
 *         new MaterialSetInstance(model.getMaterialSet()), null);
 * instance.getPosing().play("idle", true);
 * instance.tick(deltaSeconds);
 * }</pre>
 */
@Getter
public class ModelInstance implements AutoCloseable {

    /** Vanilla-pipeline ambient multiplier. {@code 1} disables the extra enhancement. */
    public static final float DEFAULT_AMBIENT_LIGHT_ENHANCEMENT = 1.5f;

    private final Model model;
    private AnimationLod animationLod = AnimationLod.EVERY_FRAME;

    /**
     * Selects how often animation sampling may be skipped for this instance.
     *
     * @param policy per-instance animation sampling policy
     * @throws NullPointerException if the policy is null
     */
    public void setAnimationLod(AnimationLod policy) {
        animationLod = Objects.requireNonNull(policy);
    }

    private final SkeletonInstance skeletonInstance;

    private final MaterialSetInstance materialInstance;

    @Nullable
    private ModelInstanceData data;

    @NotNull
    private MorphInstance morph;

    @Setter
    private MeshMode meshMode;

    private float ambientLightEnhancement = DEFAULT_AMBIENT_LIGHT_ENHANCEMENT;

    private DepthBias depthBias = DepthBias.NONE;

    private ModelLightingMode lightingMode = ModelLightingMode.PBR;

    /**
     * Selects instance-local lighting without changing materials, geometry or animation ownership.
     *
     * @param lightingMode lighting mode for this instance
     * @throws NullPointerException if the mode is null
     */
    public void setLightingMode(ModelLightingMode lightingMode) {
        this.lightingMode = Objects.requireNonNull(lightingMode, "lightingMode");
    }

    /**
     * Sets an instance-local raster depth offset. Ordinary models keep {@link DepthBias#NONE};
     * overlays may opt into {@link DepthBias#DECAL}. Set on the render thread before drawing.
     * This does not change transforms, picking or collision, and is not persisted across reloads.
     *
     * @param depthBias raster offset policy for this instance
     * @throws NullPointerException if the policy is null
     */
    public void setDepthBias(DepthBias depthBias) {
        this.depthBias = Objects.requireNonNull(depthBias, "depthBias");
    }

    /**
     * Optional pose driver — the animation source that advances this instance's pose one tick at a time.
     * {@code null} for a static instance. Set by the host (e.g. an {@code FsmPoseDriver}); advanced via
     * {@link #animate(float)}, separately from {@link #update()}.
     */
    @Nullable
    private PoseDriver poseDriver;

    /**
     * Optional render-frame writer for the instance root. This is a separate ownership slot from
     * {@link #poseDriver}; logical publishers advance root state, while render sampling only writes it.
     */
    @Nullable
    private RootTransformDriver rootTransformDriver;

    /** Optional scope-owned batch renderer. When present, it replaces the two legacy drivers. */
    @Nullable
    private AnimationRenderPort animationRenderPort;

    private ModelPosing posing;

    private boolean closed;
    private Object sampledRenderFrame;

    /**
     * The single ordered pipeline driving this instance's procedural stages
     * (apply / IK / physics / anchors, plus any user modules mounted between
     * them). Advanced via {@link #tick(float)} or the physics entry points.
     */
    @Getter
    private final ModelTickLoop tickLoop;

    /** True when the physics runtime already sampled the pose for this render frame. */
    private boolean frameSamplePrepared;
    private boolean framePipelinePrepared;
    private long framePipelineVersion;

    private boolean shouldUpdate;
    /** Last skeleton result consumed by {@link #update()}. */
    private long flushedSkeletonVersion;
    private long materialMorphVersion;
    private Object preparedRenderFrame;
    private final BitSet materialMorphChanges = new BitSet();

    /**
     * Creates a runtime instance and its skeleton, material and morph state.
     *
     * @param model the immutable model definition
     * @param initTransform initial root transform, or {@code null} for identity
     * @param data optional instance data
     * @param skeletonInstanceData optional skeleton instance state
     * @param materialInstance optional material state initialized by the caller
     * @param morph optional morph state initialized by the caller
     */
    public ModelInstance(Model model, @Nullable Transform initTransform,
                         @Nullable ModelInstanceData data,
                         @Nullable SkeletonInstanceData skeletonInstanceData,
                         @Nullable MaterialSetInstance materialInstance,
                         @Nullable MorphInstance morph) {
        this.model = model;
        this.data = data;
        this.meshMode = model.getMeshMode();
        this.morph = morph == null ? new MorphInstance<>(model.getMorph()) : morph;
        this.skeletonInstance = new SkeletonInstance(this, model.getSkeleton(), initTransform, skeletonInstanceData);
        this.materialInstance = materialInstance;
        this.shouldUpdate = false;
        this.flushedSkeletonVersion = skeletonInstance.getVersion();
        this.frameSamplePrepared = false;
        this.tickLoop = new ModelTickLoop(this);
        if (model.getModelData() != null) {
            try {
                model.getModelData().configureInstance(this);
            } catch (RuntimeException | Error failure) {
                try { close(); } catch (RuntimeException cleanup) { failure.addSuppressed(cleanup); }
                throw failure;
            }
        }
    }

    /**
     * Creates an instance for animation and physics without allocating renderer material state.
     *
     * @param model model supplying the skeleton and morph definitions
     * @param root initial root transform, or {@code null} for identity
     * @return a new instance with no per-instance renderer material state
     */
    public static ModelInstance forSimulation(Model model, @Nullable Transform root) {
        return new ModelInstance(model, root, null, null, null, null);
    }

    /**
     * Lazily composes the common posing driver; playback controls install it when requested.
     *
     * @return the active posing controller belonging to this model, or its lazily created controller
     */
    public synchronized ModelPosing getPosing() {
        if (poseDriver instanceof ModelPoseBinding binding
                && binding.source() instanceof ModelPosing active && active.model() == this) {
            return active;
        }
        if (posing == null) posing = new ModelPosing(this);
        return posing;
    }

    /**
     * Replaces the pose owner. Animation sources must be installed through
     * {@link ModelPoseBinding#install(ModelInstance, PoseDriver)}; {@code null} remains available
     * for the current owner's cleanup path.
     *
     * @param poseDriver binding owned by this instance, or {@code null} to clear the slot
     * @throws IllegalArgumentException if a non-null driver is not a binding owned by this model
     */
    public void setPoseDriver(@Nullable PoseDriver poseDriver) {
        if (poseDriver != null && !(poseDriver instanceof ModelPoseBinding)) {
            throw new IllegalArgumentException("poseDriver must be a ModelPoseBinding or null");
        }
        if (poseDriver instanceof ModelPoseBinding binding && binding.model() != this) {
            throw new IllegalArgumentException("poseDriver belongs to another model instance");
        }
        this.poseDriver = poseDriver;
    }

    /**
     * Installs a root owner, rejecting a driver that already belongs to another instance.
     * @param rootTransformDriver driver reserved for this instance or declaring no owner;
     *                            {@code null} clears the slot
     */
    public void setRootTransformDriver(@Nullable RootTransformDriver rootTransformDriver) {
        if (rootTransformDriver != null && rootTransformDriver.owner() != null
                && rootTransformDriver.owner() != this) {
            throw new IllegalArgumentException("rootTransformDriver belongs to another model instance");
        }
        RootTransformDriver previous = this.rootTransformDriver;
        if (previous == rootTransformDriver) {
            return;
        }
        this.rootTransformDriver = rootTransformDriver;
        if (previous != null) {
            previous.detach(this);
        }
    }

    /**
     * Installs the render endpoint for committed animation targets.
     *
     * <p>The port samples the target batch in the scope's registration order. It is deliberately
     * separate from the legacy root/pose driver slots so migration can reject two render paths
     * rather than silently running both.
     *
     * @param animationRenderPort render endpoint, or {@code null} to clear it
     */
    public void setAnimationRenderPort(@Nullable AnimationRenderPort animationRenderPort) {
        this.animationRenderPort = animationRenderPort;
    }

    /**
     * Reads the sprite set selected for this material. A simulation-only instance uses the
     * first authored set.
     *
     * @param mat material with at least one authored sprite set
     * @return the selected sprite set, borrowed from the material
     */
    public SpriteSet getMaterialFrame(Material mat) {
        if (materialInstance == null) return mat.getSprites().getFirst();
        return materialInstance.getSpriteSet(mat);
    }

    /**
     * Reads the current sprite from the selected material set. Without per-instance material
     * state this uses sprite zero of the first authored set.
     *
     * @param mat material with at least one authored sprite set
     * @return the selected sprite, or {@code null} for a foreign material when material state is installed
     */
    public Sprite getMaterialSprite(Material mat) {
        if (materialInstance == null) return mat.getSprites().getFirst().getSprite(0);
        return materialInstance.getSprite(mat);
    }

    /**
     * Sets the additional ambient-light multiplier used by compatible render backends.
     * Minecraft applies it only on the vanilla (non-Iris) shader path.
     *
     * @param enhancement finite multiplier, clamped to the inclusive range zero to 10000
     * @throws IllegalArgumentException if the multiplier is not finite
     */
    public void setAmbientLightEnhancement(float enhancement) {
        if (!Float.isFinite(enhancement)) {
            throw new IllegalArgumentException("ambient light enhancement must be finite");
        }
        ambientLightEnhancement = Math.clamp(enhancement, 0f, 10000f);
    }

    /**
     * Sets the ambient-light multiplier to its neutral value of one. This leaves the instance's
     * lighting mode intact; the neutral value is distinct from the default enhancement.
     */
    public void disableAmbientLightEnhancement() {
        setAmbientLightEnhancement(1f);
    }

    /**
     * Requests a full skeleton update for the next pose evaluation. Call {@link #updateImmediate()}
     * to request the update and flush instance state in the same call.
     */
    public void forceUpdate() {
        skeletonInstance.setShouldUpdate(true);
    }

    /**
     * Refreshes the instance's update flag. A pending or unflushed skeleton pose, pending morph
     * or material changes, or an installed procedural tick module can request work.
     *
     * @return the newly computed update flag
     */
    public boolean checkForUpdate() {
        shouldUpdate = skeletonInstance.checkShouldUpdate()
                || skeletonInstance.getVersion() != flushedSkeletonVersion
                || morph.shouldUpdate() ||
                (materialInstance != null && materialInstance.isDirty())
                || tickLoop.hasProceduralModules();
        return shouldUpdate;
    }

    /**
     * Requests a full skeleton refresh and immediately runs {@link #update()}.
     * Animation time and physical simulation are advanced separately by the host.
     */
    public void updateImmediate() {
        forceUpdate();
        update();
    }

    /**
     * Advance the attached {@link PoseDriver} by {@code dt} seconds, writing the resulting pose into this
     * instance's skeleton / morph / material. The host calls this on its tick thread, then calls
     * {@link #update()} (on the tick or render thread) to prepare the pose for a render backend. No-op when no driver
     * is attached. This deliberately stays out of {@link #update()} so the render-thread {@code update()}
     * path never drives animation.
     *
     * @param dt logical time step passed to the attached driver, in seconds
     */
    public void animate(float dt) {
        if (poseDriver != null) {
            poseDriver.tick(dt);
        }
    }

    /**
     * Compatibility access to the physical state owned by the standard skeleton.
     *
     * @return the attached ragdoll, including a disabled adapter, or {@code null} when no adapter is attached
     */
    @Nullable
    public SkeletonRagdoll getRagdoll() { return skeletonInstance.getRelaxation(); }

    /**
     * Enables relaxation in a standalone physics world, moving an existing shared attachment into
     * standalone simulation if needed. A new attachment uses the default profile; an existing
     * attachment keeps its profile.
     *
     * @return the skeleton-owned adapter, or {@code null} when the physics backend is unavailable
     * @throws IllegalStateException if this model instance is closed
     */
    @Nullable
    public SkeletonRagdoll enablePhysics() { return skeletonInstance.relaxStandalone(); }

    /**
     * Enables standalone relaxation with the requested profile. The skeleton can reuse its adapter
     * with the same profile; switching profiles replaces the adapter.
     *
     * @param profile requested ragdoll profile, or {@code null} for the default settings
     * @return the active standalone adapter, or {@code null} when the physics backend is unavailable
     * @throws IllegalStateException if this model instance is closed
     */
    @Nullable
    public SkeletonRagdoll enablePhysics(SkeletonRagdoll.Profile profile) {
        return skeletonInstance.relaxStandalone(profile);
    }

    /**
     * Enables relaxation in the specified shared physics scene. The scene manages the shared
     * simulation; the skeleton retains ownership of its adapter.
     *
     * @param scene open shared scene to join
     * @param profile requested ragdoll profile, or {@code null} for the default settings
     * @return the active shared-scene adapter, or {@code null} when the physics backend is unavailable
     * @throws NullPointerException if the scene is null
     * @throws IllegalStateException if the model instance or scene is closed
     */
    @Nullable
    public SkeletonRagdoll enablePhysics(ModelPhysicsScene scene, @Nullable SkeletonRagdoll.Profile profile) {
        return skeletonInstance.relax(scene, profile);
    }

    /**
     * Returns to animated motion and invalidates the prepared frame. The disabled ragdoll stays
     * attached for reuse. Use {@link #detachPhysics()} to close it.
     */
    public void disablePhysics() { skeletonInstance.resumeAnimation(); }

    /**
     * Disconnects and closes the current ragdoll, clears its pose drive and invalidates the
     * prepared frame. A later {@link #enablePhysics()} can create a fresh attachment.
     */
    public void detachPhysics() { skeletonInstance.detachRelaxation(); }

    /** Clears cached render-frame preparation so the next sample evaluates from scratch. */
    public void invalidatePreparedFrame() {
        frameSamplePrepared = false;
        framePipelinePrepared = false;
        sampledRenderFrame = null;
        preparedRenderFrame = null;
    }

    /**
     * Checks the lifetime of this instance before an operation that needs live model state.
     *
     * @throws IllegalStateException if the instance has been closed
     */
    public void requireOpen() {
        if (closed) throw new IllegalStateException("model instance is closed");
    }

    /**
     * Advances the full procedural pipeline (apply / IK / physics / user
     * modules / anchors) by {@code deltaTime} seconds. This is the single entry the
     * tick loop framework exposes; physics stepping and IK solving happen in
     * their mounted modules.
     *
     * @param deltaTime elapsed logical time passed to tick modules, in seconds
     * @throws IllegalStateException if the instance is closed, the pipeline is already evaluating,
     *         or active shared physics requires the scene to advance the model
     */
    public void tick(float deltaTime) {
        requireOpen();
        tickLoop.tick(deltaTime);
    }

    /**
     * Advances physics through the tick loop without requiring an attached pose driver.
     *
     * @param dt time step in seconds, used when relaxation is enabled
     * @throws IllegalStateException if a positive finite step is requested for active shared physics
     */
    public void simulatePhysics(float dt) {
        SkeletonRagdoll relaxation = skeletonInstance.getRelaxation();
        if (relaxation == null || !relaxation.enabled()) return;
        tickLoop.tick(dt);
    }

    /**
     * Unified render-frame entry for animated physical models. Animation is
     * sampled before IK and Box3D consume it, then physics writes the final
     * pose back to the skeleton. A later backend {@link #sample(float)} call
     * consumes the prepared marker instead of sampling over that result.
     *
     * @param partialTick render interpolation fraction for an active physics frame
     * @param deltaSeconds elapsed time in seconds; only finite positive steps advance the frame
     * @throws IllegalStateException if an active shared-scene model is advanced here instead of by the scene
     */
    public void evaluatePhysicsFrame(float partialTick, float deltaSeconds) {
        SkeletonRagdoll relaxation = skeletonInstance.getRelaxation();
        if (relaxation == null || !relaxation.enabled()) return;
        evaluateFrame(partialTick, deltaSeconds);
    }

    /**
     * Standard frame entry for animated, relaxed and pose-driven skeletons alike.
     *
     * @param partialTick finite interpolation fraction used for a frame that advances
     * @param deltaSeconds elapsed time in seconds; only finite positive steps advance the frame
     * @throws IllegalArgumentException if the step advances and the interpolation fraction is non-finite
     * @throws IllegalStateException if the instance is closed
     */
    public void evaluateFrame(float partialTick, float deltaSeconds) {
        requireOpen();
        if (!(deltaSeconds > 0f) || !Float.isFinite(deltaSeconds)) return;
        beginFrameSample(partialTick);
        tickLoop.tick(deltaSeconds);
        markFrameEvaluated();
    }

    /** Marks the current render frame as prepared for the current skeleton version. */
    public void markFrameEvaluated() {
        framePipelinePrepared = true;
        framePipelineVersion = skeletonInstance.getVersion();
    }

    /**
     * Compatibility entry for sampling a member before a standard shared-world batch.
     *
     * @param partialTick finite interpolation fraction for the shared sample
     * @throws IllegalArgumentException if the fraction is not finite
     * @throws IllegalStateException if the instance is closed
     */
    public void prepareSharedPhysicsFrame(float partialTick) { prepareFrameSample(partialTick); }

    /**
     * Starts a new render-frame sampling window and samples both write domains once.
     *
     * <p>Unlike {@link #prepareFrameSample(float)}, this method invalidates the previous frame's
     * prepared marker. Repeated preparation remains idempotent until the backend consumes the
     * sample with {@link #sample(float)} or {@link #sample(RenderSampleContext)}.
     *
     * @param partialTick finite interpolation fraction passed to the installed drivers
     * @throws IllegalArgumentException if the fraction is not finite
     * @throws IllegalStateException if the instance is closed
     */
    public void beginFrameSample(float partialTick) {
        requireOpen();
        if (!Float.isFinite(partialTick)) throw new IllegalArgumentException("partialTick must be finite");
        frameSamplePrepared = false;
        prepareFrameSample(partialTick);
    }

    /**
     * Samples render drivers once for the current frame if not already prepared.
     *
     * @param partialTick finite interpolation fraction for a sample that has not yet been prepared
     * @throws IllegalArgumentException if the fraction is not finite
     * @throws IllegalStateException if the instance is closed
     */
    public void prepareFrameSample(float partialTick) {
        requireOpen();
        if (!Float.isFinite(partialTick)) throw new IllegalArgumentException("partialTick must be finite");
        if (!frameSamplePrepared) {
            sampleDrivers(partialTick);
            frameSamplePrepared = true;
        }
    }

    /**
     * Cross-backend/view sampling is keyed by the standard render frame identity.
     *
     * @param partialTick interpolation fraction for a new sample
     * @param frameToken non-null token, compared by object identity across views
     * @throws NullPointerException if the frame token is null
     */
    public void sample(float partialTick, Object frameToken) {
        java.util.Objects.requireNonNull(frameToken, "frameToken");
        if (sampledRenderFrame == frameToken) return;
        sample(partialTick);
        sampledRenderFrame = frameToken;
    }

    /**
     * Render-thread per-frame entry: forward to the attached {@link PoseDriver#sample(float)} so it can
     * interpolate + flush the pose at frame rate. The backend calls this each frame (with {@code partialTick})
     * before uploading to the GPU; {@link #update()} then flushes. No-op when no driver is attached.
     * @param partialTick finite interpolation fraction for a new frame sample
     */
    public void sample(float partialTick) {
        if (frameSamplePrepared) {
            frameSamplePrepared = false;
            return;
        }
        framePipelinePrepared = false;
        sampleDrivers(partialTick);
    }

    /**
     * Samples the committed target batch for one platform render frame.
     *
     * <p>{@code interpolationAlpha} changes only the result between two committed logical outputs.
     * It never advances animation time, controller state or playback instances.
     * @param context frame identity, interpolation fraction and render-phase inputs
     */
    public void sample(RenderSampleContext context) {
        java.util.Objects.requireNonNull(context, "context");
        if (frameSamplePrepared) {
            frameSamplePrepared = false;
            return;
        }
        framePipelinePrepared = false;
        AnimationRenderPort port = animationRenderPort;
        if (port != null) {
            port.sample(context);
            return;
        }
        sampleDrivers((float) context.interpolationAlpha());
    }

    /** Flushes the current morph and skeleton state and refreshes changed materials for render backends. */
    public void update() {
        morph.update();
        // A physics step evaluates the hierarchy itself and advances the
        // skeleton version. Re-evaluating it here would solve PMX IK a second
        // time and, more importantly, is not required before uploading that
        // already-complete result.
        SkeletonRagdoll relaxation = skeletonInstance.getRelaxation();
        boolean physicsOwnsPose = relaxation != null && relaxation.enabled();
        boolean poseDirty = skeletonInstance.checkShouldUpdate();
        boolean prepared = framePipelinePrepared && !poseDirty && framePipelineVersion == skeletonInstance.getVersion();
        if (!physicsOwnsPose && !prepared && (poseDirty || tickLoop.hasProceduralModules())) {
            tickLoop.tick(0f);
        }
        flushedSkeletonVersion = skeletonInstance.getVersion();
        updateAllMaterials();
    }

    /**
     * Whether preparing this frame again would make no changes.
     *
     * @param frameToken frame identity to compare against the last prepared token
     * @return true when the token is identical, the morph and skeleton are clean and the skeleton version is flushed
     * @throws NullPointerException if the frame token is null
     */
    public final boolean isPreparedForRenderFrame(Object frameToken) {
        java.util.Objects.requireNonNull(frameToken, "frameToken");
        return preparedRenderFrame == frameToken && !morph.isDirty() && !skeletonInstance.checkShouldUpdate()
                && skeletonInstance.getVersion() == flushedSkeletonVersion;
    }

    /**
     * One procedural evaluation per frame; explicit mutations can request another result.
     *
     * @param frameToken non-null render-frame identity shared by the participating views
     * @throws NullPointerException if the frame token is null
     */
    public void prepareRenderFrame(Object frameToken) {
        if (!isPreparedForRenderFrame(frameToken)) {
            if (checkForUpdate()) update();
            preparedRenderFrame = frameToken;
        }
    }

    /**
     * Refreshes the material and sprite frame selections for materials with newly published morph
     * changes and marks those materials dirty. Simulation-only instances leave material state untouched.
     */
    public void updateAllMaterials() {
        if (materialInstance == null) return;
        materialMorphVersion = morph.getMaterialChanges().collectSince(materialMorphVersion, materialMorphChanges);
        BitSet materialSet = materialMorphChanges;
        for (int i = materialSet.nextSetBit(0); i >= 0; i = materialSet.nextSetBit(i + 1)) {
            Material mat = materialInstance.getMaterials().getMaterials()[i];
            updateMaterialFrame(mat);
            updateSpriteFrame(mat);
            materialInstance.markMaterialDirty(mat);
        }
        materialSet.clear();
    }

    /**
     * Writes the original vertex position plus its current morph displacement into the destination.
     *
     * @param original vertex of this model
     * @param dest caller-owned vector receiving the morphed position in model coordinates
     */
    public void getVertexPosition(Vertex original, Vector3f dest) {
        morph.getVertexPos(original, dest);
    }

    /**
     * Writes the vertex normal for the mesh. A morph delta is added to the authored normal and
     * the nonzero result is normalized; without a delta the authored normal is copied as stored.
     *
     * @param original vertex of this model
     * @param mesh mesh selecting the authored normal and its morph delta
     * @param dest caller-owned vector receiving the resulting normal
     */
    public void getVertexNormal(Vertex original, Mesh mesh, Vector3f dest) {
        morph.getVertexNormal(original, mesh, dest);
    }

    /**
     * Writes the vertex UV for the given mesh and material, adding the corresponding morph offset.
     * A missing authored UV contributes zero.
     *
     * @param original vertex of this model
     * @param mesh mesh owning the UV mapping
     * @param material material selecting the UV within the mesh
     * @param dest caller-owned vector receiving the resulting UV
     */
    public void getVertexUv(Vertex original, Mesh mesh, Material material, Vector2f dest) {
        morph.getVertexUv(original, mesh, material, dest);
    }

    /**
     * Writes the cached tangent morph delta when one exists. The destination retains its incoming
     * value for a vertex without a tangent delta.
     *
     * @param original vertex of this model
     * @param dest caller-owned vector for the tangent delta
     */
    public void getVertexTangent(Vertex original, Vector4f dest) {
        morph.getVertexTangent(original, dest);
    }

    /**
     * Post-multiplies the destination by the bone's authored transform, then by its cached morph
     * transform when present. Start from identity to obtain that composition by itself.
     *
     * @param bone bone supplying the authored transform and morph key
     * @param dest caller-owned transform to compose in place
     */
    public void getBoneTransform(Bone bone, Transform dest) {
        morph.getBoneTransform(bone, dest);
    }

    /**
     * Writes the sprite's ambient value with the material's additive or multiplicative ambient
     * morph applied.
     *
     * @param material material selecting the current morph result
     * @param sprite sprite supplying the base ambient value
     * @param dest caller-owned vector receiving the resulting ambient value
     */
    public void getMaterialAmbient(Material material, Sprite sprite, Vector4f dest) {
        morph.getMaterialAmbient(material, sprite, dest);
    }

    /**
     * Writes the sprite's specular value with the material's additive or multiplicative specular
     * morph applied.
     *
     * @param material material selecting the current morph result
     * @param sprite sprite supplying the base specular value
     * @param dest caller-owned vector receiving the resulting specular value
     */
    public void getMaterialSpecular(Material material, Sprite sprite, Vector4f dest) {
        morph.getMaterialSpecular(material, sprite, dest);
    }

    /**
     * Preserves the four UV vectors supplied by the caller. In this implementation the four values
     * remain the same for every material and sprite. To read a morphed vertex UV, use
     * {@link #getVertexUv(Vertex, Mesh, Material, Vector2f)}.
     *
     * @param material material argument for the four-corner UV hook
     * @param sprite sprite argument for the four-corner UV hook
     * @param uv0 top-left UV, retained unchanged
     * @param uv1 top-right UV, retained unchanged
     * @param uv2 bottom-right UV, retained unchanged
     * @param uv3 bottom-left UV, retained unchanged
     */
    public void getMaterialUv(Material material, Sprite sprite, Vector2f uv0, Vector2f uv1, Vector2f uv2, Vector2f uv3) {

    }

    /**
     * Writes the sprite's base color, applying the material's color multiplier first and its
     * additive color second when those morph components are present.
     *
     * @param material material selecting the current morph result
     * @param sprite sprite supplying the base color
     * @param dest caller-owned vector receiving the resulting color
     */
    public void getMaterialColor(Material material, Sprite sprite, Vector4f dest) {
        morph.getMaterialColor(material, sprite, dest);
    }

    /**
     * Reads the sprite-set index requested by the material-frame morph. A nonnegative index is
     * submitted to the installed material state, which may clamp it to an available frame.
     *
     * @param material material whose sprite-set selection is being updated
     * @return the morph-requested index before clamping; {@code -1} when there is no material-frame selection
     */
    public int updateMaterialFrame(Material material) {
        int frame = morph.getMaterialFrameIndex(material);
        if (materialInstance == null || frame < 0) return frame;
        materialInstance.setCurrentMatFrame(material, frame);
        return frame;
    }

    /**
     * Reads the sprite index requested by the sprite-frame morph. A nonnegative index is
     * submitted to the installed material state for the currently selected sprite set.
     *
     * @param material material whose sprite selection is being updated
     * @return the morph-requested index before clamping; {@code -1} when there is no sprite-frame selection
     */
    public int updateSpriteFrame(Material material) {
        int frame = morph.getMaterialSpriteFrame(material);
        if (materialInstance == null || frame < 0) return frame;
        materialInstance.setCurrentSpriteFrame(material, frame);
        return frame;
    }

    /**
     * Stores the low four bits as the morph state's result-mapping value.
     *
     * @param type bit mask; bits zero through three are retained
     */
    public void setMorphResultMappingType(byte type) {
        morph.setResultMappingType((byte) (type & 0x0f));
    }

    /**
     * Binds a display sub-object to a skeleton anchor (e.g. a held item
     * following a hand anchor). The anchor module invokes the callback with the
     * anchor's current world transform after every tick; {@code null} once the
     * anchor no longer resolves.
     * @param anchorName exact authored name to follow; registration can precede resolution
     * @param attachment callback to invoke during anchor evaluation
     * @return {@code true} when the anchor stage is installed, including an existing registration,
     *         or {@code false} when the stage is unavailable
     */
    public boolean attachToAnchor(String anchorName, AnchorModule.Attachment attachment) {
        AnchorModule anchors = tickLoop.module(ModelTickLoop.SLOT_ANCHOR, AnchorModule.class);
        if (anchors == null) return false;
        anchors.attach(anchorName, attachment);
        forceUpdate();
        return true;
    }

    /**
     * Detaches a callback previously installed by {@link #attachToAnchor}.
     * @param anchorName name used to install the callback
     * @param attachment the same callback object that was registered
     * @return whether this name and callback pair was removed
     */
    public boolean detachFromAnchor(String anchorName, AnchorModule.Attachment attachment) {
        AnchorModule anchors = tickLoop.module(ModelTickLoop.SLOT_ANCHOR, AnchorModule.class);
        return anchors != null && anchors.detach(anchorName, attachment);
    }

    /**
     * Computes a skeleton anchor's current world transform without waiting for the next tick.
     * @param anchorName exact authored anchor name
     * @return a new world-space transform, or {@code null} if the anchor is unresolved
     */
    @Nullable
    public Transform anchorTransform(String anchorName) {
        return skeletonInstance.anchorTransform(anchorName);
    }

    /** Releases drivers, physics state, cached geometry and tick-loop resources. */
    @Override
    public void close() {
        if (closed) return;
        closed = true;

        RootTransformDriver rootDriver = rootTransformDriver;
        PoseDriver internalPoseDriver = poseDriver;
        RuntimeException failure = null;
        try {
            if (rootDriver != null) {
                rootDriver.detach(this);
            }
        } catch (RuntimeException detachFailure) {
            failure = detachFailure;
        }
        try {
            if (internalPoseDriver instanceof ModelPoseBinding binding) {
                binding.detach(this);
            }
        } catch (RuntimeException detachFailure) {
            failure = mergeCloseFailure(failure, detachFailure);
        }

        rootTransformDriver = null;
        animationRenderPort = null;
        poseDriver = null;
        frameSamplePrepared = false;
        framePipelinePrepared = false;
        sampledRenderFrame = null;
        preparedRenderFrame = null;

        try {
            tickLoop.destroy();
        } catch (RuntimeException destroyFailure) {
            failure = mergeCloseFailure(failure, destroyFailure);
        }
        try {
            skeletonInstance.detachRelaxation();
        } catch (RuntimeException detachFailure) {
            failure = mergeCloseFailure(failure, detachFailure);
        }
        try {
            skeletonInstance.close();
        } catch (RuntimeException closeFailure) {
            failure = mergeCloseFailure(failure, closeFailure);
        }
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * Samples both write domains in their fixed order: external root first, internal pose second.
     * Calling this once per prepared frame prevents duplicate interpolation in physics and backend
     * paths.
     */
    private boolean sampleDrivers(float partialTick) {
        if (!Float.isFinite(partialTick)) {
            throw new IllegalArgumentException("partialTick must be finite");
        }
        RootTransformDriver rootDriver = rootTransformDriver;
        if (rootDriver != null) {
            rootDriver.sampleRoot(partialTick);
        }
        PoseDriver internalPoseDriver = poseDriver;
        if (internalPoseDriver != null) {
            internalPoseDriver.sample(partialTick);
        }
        return rootDriver != null || internalPoseDriver != null;
    }

    private static RuntimeException mergeCloseFailure(
            @Nullable RuntimeException first,
            RuntimeException second
    ) {
        if (first == null) {
            return second;
        }
        first.addSuppressed(second);
        return first;
    }
}

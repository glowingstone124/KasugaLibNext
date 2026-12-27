package cn.kycraft.lattice.rendering.models.mc.proxies;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.mc.api.McModelHandle;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.AnimationRenderPort;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.LogicalStepPolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.PlaybackCommandApplierFactory;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetBinding;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetOutputEvaluator;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetPublicationFactory;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyCommandPort;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyControllerPort;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyPlaybackRoot;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyVisualPort;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Shared model host for the generic {@code proxy_model} block factory.
 *
 * <p>The default composition renders the selected native model and owns only its root transform.
 * A consuming mod may override {@link ProxyModelBlock#createProxyComposition(ProxyModelBlockEntity)}
 * to attach a typed controller, playback roots, command application and a model-pose evaluator.
 */
public final class ProxyModelProxy {
    private static final LogicalStepPolicy POLICY = LogicalStepPolicy.fixed(1.0 / 20.0, 1);

    private ProxyModelProxy() {
    }

    /**
     * Registers a block-entity proxy template in {@link BlockEntityProxyDefinitions}. At attachment
     * time the current block supplies its composition through
     * {@link ProxyModelBlock#createProxyComposition(ProxyModelBlockEntity)} if it is a proxy-model
     * block; other blocks use {@link #defaultComposition}.
     *
     * @param type block-entity type whose instances will use the template
     * @param id resource ID used to form the global block-entity proxy key
     * @throws NullPointerException if either argument is null
     * @throws IllegalStateException if this type or the resulting key is already registered
     */
    public static void register(
            BlockEntityType<ProxyModelBlockEntity> type,
            ResourceLocation id
    ) {
        BlockEntityProxyDefinitions.register(type, id, ProxyModelProxy::create);
    }

    private static ProxyComposition<ProxyModelBlockEntity, ProxyModelInput, Void, Void, Void>
    create(
            ProxyModelBlockEntity element
    ) {
        if (element.getBlockState().getBlock() instanceof ProxyModelBlock block) {
            return block.createProxyComposition(element);
        }
        return defaultComposition(element);
    }

    /**
     * Builds the default block-state-driven visual composition, with no controller, playback
     * roots or custom playback command applier. The pose evaluator initially produces a clear
     * state. Use {@link #builder} to supply the host's own playback or controller wiring.
     *
     * @param <T> concrete proxy-model block-entity type
     * @param element host with its current level and block state
     * @return the new composition for this host
     * @throws NullPointerException if the element is null
     * @throws IllegalStateException if the element has no level
     */
    public static <T extends ProxyModelBlockEntity>
    ProxyComposition<T, ProxyModelInput, Void, Void, Void>
    defaultComposition(T element) {
        return builder(element).build();
    }

    /**
     * Starts configuring one host's visual stage and deferred pose target. The initial model
     * group and placement are taken from the current block state; the host must already have a level.
     *
     * @param <T> concrete proxy-model block-entity type
     * @param element host that supplies model selection, lighting and placement
     * @return builder bound to this element
     * @throws NullPointerException if the element is null
     * @throws IllegalStateException if the element has no level
     */
    public static <T extends ProxyModelBlockEntity> CompositionBuilder<T> builder(T element) {
        return new CompositionBuilder<>(element);
    }

    private static <T extends ProxyModelBlockEntity> Transform rootTransform(T element) {
        return rootTransform(
                element, element.resolveGroup(element.getBlockState()).yOffset());
    }

    private static <T extends ProxyModelBlockEntity> Transform rootTransform(
            T element,
            float groupYOffset
    ) {
        return placementRoot(element.getBlockPos(), groupYOffset, placementYaw(element), element.visualHostTransform());
    }

    static float placementYaw(ProxyModelBlockEntity element) {
        float yaw = ProxyModelBlock.facingYaw(element.getBlockState());
        if (element.getBlockState().hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            String facing = element.getBlockState().getValue(
                    BlockStateProperties.HORIZONTAL_FACING
            ).getSerializedName();
            yaw = element.facingYaw().getOrDefault(facing, yaw + element.yawOffset());
        } else {
            yaw += element.yawOffset();
        }
        return yaw;
    }

    static Transform placementRoot(
            BlockPos pos,
            float groupYOffset,
            float yaw,
            @Nullable Transform visualHost
    ) {
        Transform anchor = visualHost == null
                ? new Transform().translate(pos.getX(), pos.getY(), pos.getZ())
                : visualHost.copy();
        return applyBlockstateYaw(anchor.translate(0.5f, groupYOffset, 0.5f), yaw);
    }

    /**
     * Applies a horizontal {@code facing} y value to the whole-model root.
     *
     * <p>Minecraft's positive blockstate Y turns a north-facing model toward east;
     * {@link Transform}'s positive Y turns it toward west. Keep that sign conversion at
     * this proxy boundary and do not delegate to element-local rotation helpers.
     */
    static Transform applyBlockstateYaw(Transform transform, float yaw) {
        return transform.rotate(0f, -yaw, 0f, true);
    }

    /**
     * Wires one proxy-model host's logical scope to its retained visual stage. Configure the
     * controller, playback roots and pose evaluator before building the host's composition.
     * The stage and deferred target belong to this builder's host; separate hosts use separate builders.
     *
     * @param <T> concrete block-entity type supplying the model
     */
    public static final class CompositionBuilder<T extends ProxyModelBlockEntity> {
        private final T element;
        private final DeferredModelPoseTarget poseTarget = new DeferredModelPoseTarget();
        private final Visual visual;
        private final List<ProxyPlaybackRoot> playbackRoots = new ArrayList<>();
        private ProxyControllerPort<ProxyModelInput, Void> controllerPort =
                ProxyControllerPort.none();
        private TargetOutputEvaluator<PoseOutput> poseEvaluator = ignored -> null;
        @Nullable
        private PlaybackCommandApplierFactory commandApplierFactory;

        private CompositionBuilder(T element) {
            this.element = Objects.requireNonNull(element, "element");
            this.visual = new Visual(element, poseTarget);
        }

        /**
         * Sets the controller port for observing block state. Each preparation updates the visual
         * placement before forwarding the observation to this port. The initial port is a no-op.
         *
         * @param controllerPort controller and observation adapter for this host
         * @return this builder
         * @throws NullPointerException if the port is null
         */
        public CompositionBuilder controller(
                ProxyControllerPort<ProxyModelInput, Void> controllerPort
        ) {
            this.controllerPort = Objects.requireNonNull(controllerPort, "controllerPort");
            return this;
        }

        /**
         * Sets the evaluator for the deferred model-pose target. Logical evaluation supplies a pose
         * publication even when the model has not mounted; a null output clears the pose.
         *
         * @param evaluator function computing the pose from the logical step
         * @return this builder
         * @throws NullPointerException if the evaluator is null
         */
        public CompositionBuilder poseEvaluator(TargetOutputEvaluator<PoseOutput> evaluator) {
            this.poseEvaluator = Objects.requireNonNull(evaluator, "evaluator");
            return this;
        }

        /**
         * Appends a playback root in registration order. The built composition snapshots the
         * accumulated list for use when its scope is constructed.
         *
         * @param root playback root for the logical scope
         * @return this builder
         * @throws NullPointerException if the root is null
         */
        public CompositionBuilder playbackRoot(ProxyPlaybackRoot root) {
            playbackRoots.add(Objects.requireNonNull(root, "root"));
            return this;
        }

        /**
         * Selects the factory used to apply playback commands in the logical scope. Leaving the
         * factory unset retains the scope's default applier.
         *
         * @param factory playback command applier factory
         * @return this builder
         * @throws NullPointerException if the factory is null
         */
        public CompositionBuilder commandApplier(PlaybackCommandApplierFactory factory) {
            this.commandApplierFactory = Objects.requireNonNull(factory, "factory");
            return this;
        }

        /**
         * Returns a live lookup of the first mounted part in visual-stage order. Query it when
         * needed: mounts and group replacements can change the returned instance.
         *
         * @return supplier yielding the current primary model, or null while no part is mounted
         */
        public Supplier<@Nullable ModelInstance> modelInstance() {
            return visual::instance;
        }

        /**
         * Builds the composition with one fixed logical step of {@code 1/20} second at most per
         * advance. The block state becomes controller input; the rigid-part bindings precede the
         * deferred pose binding. The composition retains the visual stage and snapshots its playback
         * roots. Host writeback and the host-command port are no-ops.
         *
         * @return composition for this builder's block entity
         */
        public ProxyComposition<T, ProxyModelInput, Void, Void, Void>
        build() {
            List<TargetBinding<?>> targets = new ArrayList<>(visual.targetBindings());
            targets.add(new TargetBinding<>(
                    poseTarget, poseEvaluator, new TargetPublicationFactory<>()));
            return ProxyComposition.<T, ProxyModelInput, Void, Void, Void>of(
                    POLICY,
                    element -> new ProxyModelInput(element.getBlockState()),
                    new ProxyControllerPort<>() {
                        @Override
                        public void prepare(ProxyModelInput input) {
                            visual.prepareLogicalStep(input.state());
                            controllerPort.prepare(input);
                        }

                        @Override
                        public cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope
                                .RuntimeController<Void> controller() {
                            return controllerPort.controller();
                        }

                        @Override
                        public Void output() {
                            return controllerPort.output();
                        }
                    },
                    (ignored, output) -> {
                    },
                    ProxyCommandPort.none(),
                    visual,
                    targets,
                    playbackRoots,
                    commandApplierFactory
            );
        }
    }

    private static final class Visual<T extends ProxyModelBlockEntity>
            implements ProxyVisualPort<T, Void> {
        private final T element;
        private final DeferredModelPoseTarget poseTarget;
        private final ProxyModelSelection selection;
        private final RigidPartVisualStage stage;
        private CompiledModelGroup activeGroup;
        @Nullable
        private AnimationRenderPort renderPort;

        private Visual(
                T element,
                DeferredModelPoseTarget poseTarget
        ) {
            this.element = element;
            this.poseTarget = poseTarget;
            selection = element.selection();
            activeGroup = selection.resolve(element.getBlockState());
            stage = createStage(element, activeGroup);
        }

        private static <U extends ProxyModelBlockEntity> RigidPartVisualStage createStage(
                U element,
                CompiledModelGroup group
        ) {
            Level level = element.getLevel();
            if (level == null) {
                throw new IllegalStateException("proxy model block entity requires a level");
            }
            return new RigidPartVisualStage(
                    element.visualIdentity(),
                    group,
                    () -> null,
                    rootTransform(element, group.yOffset()),
                    element.lightProbeOffset(),
                    (part, instanceLoc) -> {
                        McModelHandle handle = McModelHandle.of(
                                part.model(), part.modelName(), instanceLoc, null);
                        return element.lightingMode() == null
                                ? handle
                                : handle.setLightingMode(element.lightingMode());
                    }
            );
        }

        private List<TargetBinding<?>> targetBindings() {
            return stage.targetBindings();
        }

        private void prepareLogicalStep(BlockState state) {
            CompiledModelGroup group = selection.resolve(state);
            stage.prepareLogicalStep(rootTransform(element, group.yOffset()));
        }

        @Override
        public boolean isReady(T ignored) {
            return true;
        }

        @Override
        public void bind(AnimationRenderPort logicalRenderPort) {
            renderPort = Objects.requireNonNull(logicalRenderPort, "logicalRenderPort");
            stage.bind(renderPort);
            bindPoseTarget();
        }

        @Override
        public void publishFrame(Void frame) {
            stage.publishFrame(rootTransform(element, activeGroup.yOffset()));
        }

        @Override
        public void tick(T current) {
            CompiledModelGroup selected = selection.resolve(current.getBlockState());
            if (!selected.id().equals(activeGroup.id())) {
                if (!stage.replaceGroup(
                        selected, rootTransform(current, selected.yOffset()))) {
                    return;
                }
                activeGroup = selected;
            }
            stage.maintainVisuals();
            bindPoseTarget();
        }

        @Override
        public void suspend() {
            stage.suspend();
        }

        @Override
        public void resume() {
            stage.resume();
        }

        @Override
        public boolean rebind(T current) {
            CompiledModelGroup selected = selection.resolve(current.getBlockState());
            if (!selected.id().equals(activeGroup.id())) {
                if (!stage.replaceGroup(
                        selected, rootTransform(current, selected.yOffset()))) {
                    return false;
                }
                activeGroup = selected;
            }
            boolean ready = stage.rebind();
            bindPoseTarget();
            return ready;
        }

        @Override
        public void close() {
            stage.close();
        }

        private void bindPoseTarget() {
            ModelInstance instance = instance();
            if (instance != null) {
                poseTarget.rebind(instance);
            }
        }

        private @Nullable ModelInstance instance() {
            return stage.primaryInstance();
        }
    }
}

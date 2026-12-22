package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.rendering.models.mc.api.McModelHandle;
import cn.kycraft.lattice.rendering.models.mc.proxies.CompiledModelGroup;
import cn.kycraft.lattice.rendering.models.mc.proxies.DeferredModelPoseTarget;
import cn.kycraft.lattice.rendering.models.mc.proxies.ModelPart;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelBlock;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelInput;
import cn.kycraft.lattice.rendering.models.mc.proxies.RigidPartVisualStage;
import cn.kycraft.lattice.rendering.models.mc.proxies.BlockEntityProxyDefinitions;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.AnimationRenderPort;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.LogicalStepPolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RuntimeController;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetBinding;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetOutputEvaluator;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetPublicationFactory;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyCommandPort;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyControllerPort;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyVisualPort;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Proxy composition for {@link LivePreviewBlockEntity}.
 *
 * <p>The preview block hosts exactly one model part per attachment and reuses the shared
 * {@link RigidPartVisualStage} and {@link McModelHandle} lifecycle, so resource reloads, model
 * light/particle components and block removal follow the same ownership rules as other proxy
 * model hosts. Selecting a different model closes the session and creates a new composition.
 */
public final class LivePreviewProxy {
    private static final LogicalStepPolicy POLICY = LogicalStepPolicy.fixed(1.0 / 20.0, 1);

    private LivePreviewProxy() {
    }

    /**
     * Registers the proxy attachment template for the preview block entity type.
     *
     * @param type registered preview block entity type
     * @param id definition id
     */
    public static void register(BlockEntityType<LivePreviewBlockEntity> type, ResourceLocation id) {
        BlockEntityProxyDefinitions.register(type, id, LivePreviewProxy::create);
    }

    static ProxyComposition<LivePreviewBlockEntity, ProxyModelInput, Void, Void, Void> create(
            LivePreviewBlockEntity element
    ) {
        DeferredModelPoseTarget poseTarget = new DeferredModelPoseTarget();
        TargetOutputEvaluator<PoseOutput> poseEvaluator = ignored -> null;
        Visual visual = new Visual(element, poseTarget);
        List<TargetBinding<?>> targets = new ArrayList<>(visual.targetBindings());
        targets.add(new TargetBinding<>(poseTarget, poseEvaluator, new TargetPublicationFactory<>()));
        return ProxyComposition.of(
                POLICY,
                host -> new ProxyModelInput(host.getBlockState()),
                new ProxyControllerPort<>() {
                    @Override
                    public void prepare(ProxyModelInput input) {
                        visual.prepareLogicalStep(input.state());
                    }

                    @Override
                    public RuntimeController<Void> controller() {
                        return RuntimeController.none();
                    }

                    @Override
                    public Void output() {
                        return null;
                    }
                },
                (ignored, output) -> {
                },
                ProxyCommandPort.none(),
                visual,
                targets
        );
    }

    static Transform rootTransform(LivePreviewBlockEntity element) {
        BlockPos pos = element.getBlockPos();
        float yaw = ProxyModelBlock.facingYaw(element.getBlockState()) + element.yawOffset();
        return new Transform()
                .translate(pos.getX(), pos.getY(), pos.getZ())
                .translate(0.5f, 0f, 0.5f)
                .rotate(0f, -yaw, 0f, true);
    }

    private static final class Visual implements ProxyVisualPort<LivePreviewBlockEntity, Void> {
        private final LivePreviewBlockEntity element;
        private final DeferredModelPoseTarget poseTarget;
        private final RigidPartVisualStage stage;

        private Visual(LivePreviewBlockEntity element, DeferredModelPoseTarget poseTarget) {
            this.element = Objects.requireNonNull(element, "element");
            this.poseTarget = Objects.requireNonNull(poseTarget, "poseTarget");
            CompiledModelGroup group = CompiledModelGroup.single(
                    "preview",
                    new ModelPart(element.model(), null, new Transform(), null)
            );
            this.stage = new RigidPartVisualStage(
                    element.visualIdentity(),
                    group,
                    () -> null,
                    rootTransform(element),
                    (part, instanceLoc) -> McModelHandle.of(
                            part.model(), part.modelName(), instanceLoc, null)
            );
        }

        private List<TargetBinding<?>> targetBindings() {
            return stage.targetBindings();
        }

        private void prepareLogicalStep(BlockState state) {
            stage.prepareLogicalStep(rootTransform(element));
        }

        @Override
        public boolean isReady(LivePreviewBlockEntity ignored) {
            return true;
        }

        @Override
        public void bind(AnimationRenderPort logicalRenderPort) {
            Objects.requireNonNull(logicalRenderPort, "logicalRenderPort");
            stage.bind(logicalRenderPort);
            bindPoseTarget();
        }

        @Override
        public void publishFrame(Void frame) {
            stage.publishFrame(rootTransform(element));
        }

        @Override
        public void tick(LivePreviewBlockEntity current) {
            stage.maintainVisuals();
            bindPoseTarget();
            element.reportModelMounted(stage.mountedPartCount() == stage.partCount());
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
        public boolean rebind(LivePreviewBlockEntity current) {
            boolean ready = stage.rebind();
            bindPoseTarget();
            element.reportModelMounted(stage.mountedPartCount() == stage.partCount());
            return ready;
        }

        @Override
        public void close() {
            element.reportModelMounted(false);
            stage.close();
        }

        private void bindPoseTarget() {
            ModelInstance instance = stage.primaryInstance();
            if (instance != null) {
                poseTarget.rebind(instance);
            }
        }
    }
}

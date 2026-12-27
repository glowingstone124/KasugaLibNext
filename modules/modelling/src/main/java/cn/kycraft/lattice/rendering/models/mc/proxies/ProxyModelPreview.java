package cn.kycraft.lattice.rendering.models.mc.proxies;

import cn.kycraft.lattice.rendering.models.mc.api.McModelAssemblies;
import cn.kycraft.lattice.rendering.models.mc.api.ModelLightingDefaults;
import cn.kycraft.lattice.rendering.models.mc.backend.UmlPreviewSource;
import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.LatticeModelPipelines;
import cn.kycraft.lattice.rendering.models.mc.scene.LayerLayout;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.models.uml.backend.ModelLightingMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Renders the selected geometry of non-ticking proxy blocks. Each preview shares private
 * model instances across placements and releases them on the render thread when closed.
 * Drawing leaves the block entity's world animation session and visual host untouched.
 */
public final class ProxyModelPreview implements AutoCloseable {
    private final Map<McModelAssemblies.Reference, UmlPreviewSource> models = new HashMap<>();
    private final boolean world;

    /** Creates a preview for a private UI render target. */
    public ProxyModelPreview() {
        this(false);
    }

    private ProxyModelPreview(boolean world) {
        this.world = world;
    }

    /**
     * Creates a preview for schematic geometry drawn directly in the world pass.
     *
     * @return a render-thread cache to close when its host unloads
     */
    public static ProxyModelPreview forWorld() {
        return new ProxyModelPreview(true);
    }

    /**
     * Draws a block on the render thread, resolving its model group from the captured state.
     * Unpublished parts are retried on the next frame.
     *
     * @param entity source of the block state, facing and lighting settings
     * @param context borrowed preview context with the pose at the lower corner of this block
     */
    public void render(ProxyModelBlockEntity entity, MinecraftModelSource.Context context) {
        renderParts(entity, context.pose(), part -> draw(part, entity.lightingMode(), context));
    }

    static void renderParts(ProxyModelBlockEntity entity, PoseStack pose, Consumer<CompiledModelPart> draw) {
        CompiledModelGroup group = entity.resolveGroup(entity.getBlockState());
        renderParts(group, ProxyModelProxy.placementYaw(entity), pose, draw);
    }

    static void renderParts(CompiledModelGroup group, float yaw, PoseStack pose, Consumer<CompiledModelPart> draw) {
        pose.pushPose();
        try {
            pose.mulPose(ProxyModelProxy.placementRoot(BlockPos.ZERO, group.yOffset(), yaw, null).transform());
            for (CompiledModelPart part : group.parts()) {
                pose.pushPose();
                try {
                    pose.mulPose(part.local().transform());
                    draw.accept(part);
                } finally {
                    pose.popPose();
                }
            }
        } finally {
            pose.popPose();
        }
    }

    private void draw(CompiledModelPart part, @Nullable ModelLightingMode lighting, MinecraftModelSource.Context context) {
        McModelAssemblies.Reference key = new McModelAssemblies.Reference(part.model(), part.modelName());
        UmlPreviewSource source = models.computeIfAbsent(key, this::createSource);
        MinecraftModelSource.Snapshot snapshot = source.snapshot(LayerLayout.ASSEMBLED, context.partialTick());
        ModelInstance instance = source.instance();
        if (snapshot == null || instance == null) return;
        instance.setLightingMode(lighting != null ? lighting : ModelLightingDefaults.resolve(part.model()));
        snapshot.render(context);
    }

    private UmlPreviewSource createSource(McModelAssemblies.Reference reference) {
        Supplier<Model> model = () -> {
            McModelAssemblies.PublishedSource asset = LatticeModelPipelines.publishedSource(reference);
            return asset == null ? null : asset.pipeline().getModel(asset.key());
        };
        return world ? UmlPreviewSource.forWorld(model) : new UmlPreviewSource(model);
    }

    /** Releases the private CPU and GPU instances owned by this preview. */
    @Override
    public void close() {
        models.values().forEach(UmlPreviewSource::close);
        models.clear();
    }
}

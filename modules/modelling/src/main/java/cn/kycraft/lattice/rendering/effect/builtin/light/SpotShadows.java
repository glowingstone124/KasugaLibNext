package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.client.loading.LoadingIndicator;
import cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import cn.kycraft.lattice.rendering.effect.post.PostProcessContext;
import cn.kycraft.lattice.rendering.effect.post.PostProcessTargetDescriptor;
import cn.kycraft.lattice.rendering.effect.post.PostProcessTargetPool;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import cn.kycraft.lattice.rendering.lighting.LightBuffer;
import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.mc.backend.MCBackend;
import cn.kycraft.lattice.rendering.models.mc.backend.ModelShadowBatch;
import cn.kycraft.lattice.rendering.models.mc.backend.RenderState;
import cn.kycraft.lattice.rendering.models.mc.backend.data_type.LatticeShaderInstance;
import cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import cn.kycraft.lattice.rendering.output.mc.WorldRenderScope;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.opengl.GL11;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** A shared, demand-sized atlas for spots and rectangular emitter samples. */
final class SpotShadows {
    private static final String[] LAYERS = {"solid_shadow", "first_shadow", "second_shadow"};
    private final PostProcessTargetDescriptor[] layers = new PostProcessTargetDescriptor[LAYERS.length];
    private final RenderTarget[] targets = new RenderTarget[LAYERS.length];
    private int[] indices = new int[0];
    private float[] radii = new float[0];
    private SpotShadowView[] views = new SpotShadowView[0];
    private int maxTextureSize;
    private int columns;
    private int rows;
    private int side;
    private int filterSamples;
    private boolean translucent;
    private final TerrainShadows terrain;
    private final ModelShadowBatch geometry = new ModelShadowBatch();
    private final RenderShaderHandle modelShader;
    private final RenderShaderHandle blockShader;
    private final RenderType modelType;
    private final RenderType blockType;
    private String capturing;

    SpotShadows(RenderPipelineRegistrar registrar) {
        terrain = new TerrainShadows(registrar);
        modelShader = registrar.shader(RenderShaderDescriptor.builder(WorldLights.id("model_shadow"),
                RenderState.UML_VERTEX_FORMAT).factory(LatticeShaderInstance::new).build()).handle();
        blockShader = registrar.shader(RenderShaderDescriptor.builder(WorldLights.id("block_shadow"),
                DefaultVertexFormat.BLOCK).resource().build()).handle();
        modelType = type(modelShader, RenderState.UML_VERTEX_FORMAT, RenderState.UML_TEXTURE_STATE);
        blockType = type(blockShader, DefaultVertexFormat.BLOCK, RenderStateShard.BLOCK_SHEET_MIPPED);
        registrar.world(RenderPipelineDescriptor.builder(WorldLights.id("shadow_capture"), RenderPhase.AFTER_SOLID_BLOCKS)
                .build(), world -> {
            geometry.clear();
            capturing = WorldLights.activeCount() > 0 ? world.viewId() : null;
        });
    }

    private static RenderType type(RenderShaderHandle shader, VertexFormat format,
                                   RenderStateShard.EmptyTextureStateShard texture) {
        return RenderType.create(shader.id().toString(), format, VertexFormat.Mode.QUADS, 256, false, false,
                RenderType.CompositeState.builder().setShaderState(shader.shaderState()).setTextureState(texture)
                        .setCullState(RenderStateShard.NO_CULL).setDepthTestState(RenderStateShard.LEQUAL_DEPTH_TEST)
                        .setOutputState(RenderState.OIT_TARGET).setWriteMaskState(RenderStateShard.COLOR_DEPTH_WRITE)
                        .createCompositeState(false));
    }

    private void sizeAtlas(int slots) {
        if (slots <= columns * rows && slots * 4 > columns * rows) return;
        columns = atlasColumns(slots);
        rows = Math.ceilDiv(slots, columns);
        for (int i = 0; i < layers.length; i++) {
            layers[i] = PostProcessTargetDescriptor.builder(WorldLights.id(LAYERS[i]))
                    .fixedSize(side * columns, side * rows)
                    .colorAttachments(PostProcessTargetDescriptor.ColorFormat.RGBA16F).useDepth(true)
                    .filter(PostProcessTargetDescriptor.TextureFilter.NEAREST).clearColor(0, 0, 0, 0).build();
        }
    }

    ModelShadowBatch capture() { return capturing == null ? null : geometry; }

    void endCapture(WorldRenderPipelineContext world) {
        if (!world.viewId().equals(capturing)) geometry.clear();
        capturing = null;
    }

    // Assign slots before packing: an overflow light that requires occlusion must never
    // reach the shader as an ordinary unshadowed spot. Layout only truncates the tail.
    void prepare(List<LightFrame> lights, List<LightFrame> required, List<AreaShadows.Panel> panels, Vec3 eye) {
        LightShadowConfig.Settings config = LightShadowConfig.settings();
        if (!modelShader.isReady() || !blockShader.isReady() || LoadingIndicator.snapshot().active()) {
            Arrays.fill(indices, -1);
            AreaShadows.append(lights, panels, eye, config.density(), indices, radii, 0, false);
            geometry.clear();
            return;
        }
        if (maxTextureSize == 0) maxTextureSize = GL11.glGetInteger(GL11.GL_MAX_TEXTURE_SIZE);
        int effectiveSide = Math.min(config.resolution(), maxTextureSize);
        int budget = memoryCappedBudget(config.budget(), effectiveSide, maxTextureSize, config.memoryBudgetMiB());
        if (indices.length != budget || side != effectiveSide) {
            // Release cached layers in all views, including currently unused peeling layers,
            // before resizing or switching to a zero budget.
            if (columns > 0) releaseAtlas();
            indices = new int[budget];
            radii = new float[budget];
            views = new SpotShadowView[budget];
            side = effectiveSide;
        }
        filterSamples = config.filterSamples();
        Arrays.fill(radii, 0);
        boolean shadowsReady = terrain.ready();
        int used = assignSlots(lights, required, eye, indices, shadowsReady);
        AreaShadows.append(lights, panels, eye, config.density(), indices, radii, used, shadowsReady);
        if (indices.length == 0 || indices[0] < 0) geometry.clear();
    }

    static int memoryCappedBudget(int configured, int side, int maxTextureSize, int memoryBudgetMiB) {
        if (configured <= 0 || side <= 0 || maxTextureSize < side || memoryBudgetMiB <= 0) return 0;
        int across = maxTextureSize / side;
        // Each layer has RGBA16F color and a depth texture (allow four bytes for D24).
        long bytesPerTile = (long) side * side * LAYERS.length * (8 + 4);
        long tiles = (long) memoryBudgetMiB * 1024 * 1024 / bytesPerTile;
        int low = 0;
        int high = (int) Math.min(configured, Math.min(tiles, (long) across * across));
        while (low < high) {
            int candidate = high - (high - low) / 2;
            int columns = atlasColumns(candidate);
            if ((long) columns * Math.ceilDiv(candidate, columns) <= tiles) low = candidate;
            else high = candidate - 1;
        }
        return low;
    }

    private static int atlasColumns(int slots) {
        return (int) Math.ceil(Math.sqrt(slots));
    }

    static int assignSlots(List<LightFrame> lights, List<LightFrame> required, Vec3 eye,
                           int[] slots, boolean terrainReady) {
        Arrays.fill(slots, -1);
        int used = 0;
        for (int i = 0; i < lights.size() && used < slots.length; i++) {
            if (castsShadow(lights.get(i).source())) slots[used++] = i;
        }
        if (!terrainReady || required.isEmpty() || used == slots.length) return used;

        List<LightFrame> candidates = new ArrayList<>(required);
        candidates.sort(Comparator.comparingDouble(frame ->
                frame.position().distanceSquared(eye.x, eye.y, eye.z)));
        for (LightFrame frame : candidates) {
            if (!castsShadow(frame.source())) continue;
            slots[used++] = lights.size();
            lights.add(frame);
            if (used == slots.length) break;
        }
        return used;
    }

    private static boolean castsShadow(LightSource light) {
        return light.type() == LightSource.Type.SPOT && light.shadows() && light.intensity() > 0;
    }

    void render(PostProcessContext context, List<LightFrame> lights, int count, ByteBuffer data) {
        Vec3 eye = context.world().camera().getPosition();
        int slots = 0;
        while (slots < indices.length && indices[slots] >= 0 && indices[slots] < count) {
            int index = indices[slots];
            LightBuffer.setShadow(data, index, slots, radii[slots]);
            views[slots++] = SpotShadowView.create(lights.get(index), data, index, eye);
        }
        Arrays.fill(indices, slots, indices.length, -1);
        if (slots == 0) {
            geometry.clear();
            return;
        }
        try (WorldRenderScope ignored = new WorldRenderScope()) {
            sizeAtlas(slots);
            collect(context.world());
            translucent = !geometry.isEmpty();
            RenderSystem.disableScissor();
            RenderSystem.disableBlend();
            RenderSystem.colorMask(true, true, true, true);
            RenderSystem.depthMask(true);
            int layerCount = translucent ? layers.length : 1;
            for (int layer = 0; layer < layerCount; layer++) {
                RenderTarget target = context.acquire(layers[layer]);
                targets[layer] = target;
                target.clear(Minecraft.ON_OSX);
                target.bindWrite(false);
                int previous = layer == 2 ? targets[1].getDepthTextureId() : context.mainTarget().getColorTextureId();
                configure(modelShader.require(), layer, previous);
                configure(blockShader.require(), layer, previous);
                for (int slot = 0; slot < slots; slot++) {
                    SpotShadowView view = views[slot];
                    RenderSystem.viewport(slot % columns * side, slot / columns * side, side, side);
                    if (layer == 0) terrain.draw(context.world().level(), view);
                    geometry.draw(view.modelView(), view.projection(), modelType, blockType, layer != 0);
                }
            }
        } finally {
            geometry.clear();
        }
    }

    private boolean intersects(AABB box) {
        for (int i = 0; i < indices.length && indices[i] >= 0; i++) {
            if (views[i].intersects(box)) return true;
        }
        return false;
    }

    private void collect(WorldRenderPipelineContext world) {
        MCBackend backend = PipelineRegistry.backend();
        if (backend != null) backend.collectShadows(world, geometry, this::intersects);
        float partial = world.partialTick().getGameTimeDeltaPartialTick(false);
        Vec3 eye = world.camera().getPosition();
        for (WorldLights.ShadowProvider provider : WorldLights.SHADOW_PROVIDERS) {
            provider.collect(world.level(), this::intersects, partial, (pose, snapshot) -> {
                PoseStack stack = new PoseStack();
                stack.mulPose(pose.relativeTo(eye));
                snapshot.render(new MinecraftModelSource.Context(stack, geometry, world.projectionMatrix(),
                        partial, LightTexture.FULL_BRIGHT, world.modelViewMatrix()));
            });
        }
    }

    private static void configure(ShaderInstance shader, int layer, int previous) {
        shader.safeGetUniform("ShadowLayer").set(layer);
        shader.setSampler("PreviousDepth", previous);
    }

    void setUniforms(ShaderInstance shader) {
        shader.safeGetUniform("ShadowTileSize").set(side);
        shader.safeGetUniform("ShadowPeeling").set(translucent ? 1 : 0);
        shader.safeGetUniform("AreaFilterSamples").set(filterSamples);
    }

    RenderTarget target(int layer, RenderTarget fallback) {
        if (indices.length == 0 || indices[0] < 0) return fallback;
        return targets[translucent ? layer : 0];
    }

    void release() {
        capturing = null;
        geometry.clear();
        maxTextureSize = 0;
        releaseAtlas();
    }

    private void releaseAtlas() {
        Arrays.fill(targets, null);
        columns = rows = 0;
        for (String name : LAYERS) PostProcessTargetPool.getInstance().release(WorldLights.id(name));
    }
}

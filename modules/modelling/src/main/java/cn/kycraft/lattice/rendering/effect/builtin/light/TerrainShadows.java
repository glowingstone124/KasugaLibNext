package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.registration.minecraft.block.shape.BlockShapeBindings;
import cn.kycraft.lattice.rendering.effect.RenderPipelineRegistrar;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderHandle;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.FrustumIntersection;
import org.joml.Vector3d;
import org.lwjgl.opengl.GL11;

/** Draws the occlusion shapes of loaded terrain into a spot's existing solid depth layer. */
final class TerrainShadows {
    private static final int MAX_RADIUS = 512;
    private static final TagKey<Block> WORLD_LIGHT_OCCLUDERS = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "world_light_occluders"));
    private final RenderShaderHandle shader;

    TerrainShadows(RenderPipelineRegistrar registrar) {
        shader = registrar.shader(RenderShaderDescriptor.standard(WorldLights.id("terrain_shadow"),
                DefaultVertexFormat.POSITION_COLOR)).handle();
    }

    boolean ready() { return shader.isReady(); }

    void draw(ClientLevel level, SpotShadowView view) {
        if (!shader.isReady()) return;
        BufferBuilder vertices = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_STRIP,
                DefaultVertexFormat.POSITION_COLOR);
        Casters casters = new Casters(level, view, vertices);
        casters.collect(view.emitter(), view.range());
        MeshData mesh = vertices.build();
        if (mesh == null) return;
        ShaderInstance program = shader.require();
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(GL11.GL_LEQUAL);
        RenderSystem.depthMask(true);
        RenderSystem.disableCull();
        program.setDefaultUniforms(VertexFormat.Mode.TRIANGLE_STRIP, view.modelView(), view.projection(),
                Minecraft.getInstance().getWindow());
        program.apply();
        try {
            BufferUploader.draw(mesh);
        } finally {
            BufferUploader.reset();
            program.clear();
        }
    }

    // Thin panels can extend past the host cell. Pad every level of the traversal, including
    // section boundaries, so a grazing ray reaches the actual box even if it misses the cell.
    static boolean intersectsCasterCell(FrustumIntersection frustum, float x, float y, float z, int size) {
        float margin = 0.25f;
        return frustum.testAab(x - margin, y - margin, z - margin,
                x + size + margin, y + size + margin, z + size + margin);
    }

    private static final class Casters implements Shapes.DoubleLineConsumer {
        private final ClientLevel level;
        private final Vec3 eye;
        private final BufferBuilder vertices;
        private final FrustumIntersection frustum;
        private final PoseStack pose = new PoseStack();
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        // Bound both traversal and upload for very wide, long-range spotlights.
        private int remainingBlocks = 65_536;
        private int remainingBoxes = 8_192;

        Casters(ClientLevel level, SpotShadowView view, BufferBuilder vertices) {
            this.level = level;
            eye = view.eye();
            this.vertices = vertices;
            frustum = view.frustum();
        }

        void collect(Vector3d position, float range) {
            int x = (int) Math.floor(position.x) & ~15;
            int y = (int) Math.floor(position.y) & ~15;
            int z = (int) Math.floor(position.z) & ~15;
            // Visit concentric shells of whole sections. Under load, spend the budget on
            // blockers close to the emitter first, including those outside the eye frustum.
            for (int size = 16; size <= MAX_RADIUS / 2; size *= 2) {
                for (int dx = -2; dx <= 1; dx++) {
                    for (int dy = -2; dy <= 1; dy++) {
                        for (int dz = -2; dz <= 1; dz++) {
                            if (size > 16 && inside(dx) && inside(dy) && inside(dz)) continue;
                            visit(x + dx * size, y + dy * size, z + dz * size, size, null);
                        }
                    }
                }
                if (2 * size >= range + 16 || remainingBlocks <= 0 || remainingBoxes <= 0) return;
            }
        }

        private static boolean inside(int offset) {
            return offset == -1 || offset == 0;
        }

        private void visit(int x, int y, int z, int size, LevelChunkSection section) {
            if (remainingBlocks <= 0 || remainingBoxes <= 0) return;
            if (y >= level.getMaxBuildHeight() || y + size <= level.getMinBuildHeight()) return;
            float rx = (float) (x - eye.x);
            float ry = (float) (y - eye.y);
            float rz = (float) (z - eye.z);
            if (!intersectsCasterCell(frustum, rx, ry, rz, size)) return;
            if (size == 16) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                if (chunk == null) return;
                section = chunk.getSection(level.getSectionIndex(y));
                if (section.hasOnlyAir()) return;
            }
            if (size == 1) {
                remainingBlocks--;
                BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                if (state.isAir() || state.getRenderShape() != RenderShape.MODEL) return;
                pos.set(x, y, z);
                if (!state.canOcclude()) {
                    if (!state.is(WORLD_LIGHT_OCCLUDERS)) return;
                    // Vanilla masks bound occlusion shapes on blocks that disable face culling.
                    VoxelShape authored = BlockShapeBindings.authoredOcclusion(state);
                    if (authored != null) {
                        authored.forAllBoxes(this);
                        return;
                    }
                }
                if (state.isSolidRender(level, pos)) consume(0, 0, 0, 1, 1, 1);
                else state.getOcclusionShape(level, pos).forAllBoxes(this);
                return;
            }
            int half = size / 2;
            for (int dx = 0; dx < size; dx += half) {
                for (int dy = 0; dy < size; dy += half) {
                    for (int dz = 0; dz < size; dz += half) {
                        visit(x + dx, y + dy, z + dz, half, section);
                    }
                }
            }
        }

        @Override public void consume(double x0, double y0, double z0, double x1, double y1, double z1) {
            if (remainingBoxes <= 0) return;
            remainingBoxes--;
            double x = pos.getX() - eye.x;
            double y = pos.getY() - eye.y;
            double z = pos.getZ() - eye.z;
            LevelRenderer.addChainedFilledBoxVertices(pose, vertices,
                    (float) (x + x0), (float) (y + y0), (float) (z + z0),
                    (float) (x + x1), (float) (y + y1), (float) (z + z1), 1, 1, 1, 1);
        }
    }
}

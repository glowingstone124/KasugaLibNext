package cn.kycraft.lattice.rendering.output.mc;

import cn.kycraft.lattice.rendering.buffer.TerrainBufferLease;
import cn.kycraft.lattice.rendering.buffer.TerrainPlacement;
import cn.kycraft.lattice.rendering.buffer.VertexBufferRetirement;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongPredicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.CompiledSection;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Matrix4f;

/**
 * Short-lived view of the static terrain left behind when replacing a camera's level.
 * Holds GPU buffers and position values only. Dynamic block entities are excluded.
 * All operations including close must be performed on the render thread.
 */
public final class TerrainMeshSnapshot implements AutoCloseable {
    // A ring slot can leave the frame and wrap back to the same coordinates.
    // The token survives grid retirement but never follows a moved slot.
    private record Mesh(BlockPos origin, TerrainPlacement.Token placement, VertexBuffer buffer) {}
    private record Layer(RenderType type, List<Mesh> meshes) {}
    private final List<Layer> layers = new ArrayList<>();
    private int count;

    /** Empty view for renderers without shareable native section buffers. */
    public TerrainMeshSnapshot() {}

    /** Internal capture hook used by CameraTerrainSections. */
    @ApiStatus.Internal
    public static TerrainMeshSnapshot retain(Iterable<RenderSection> visible, LongPredicate include, int limit) {
        RenderSystem.assertOnRenderThread();
        TerrainMeshSnapshot view = new TerrainMeshSnapshot();
        if (limit <= 0) return view;
        for (RenderType type : RenderType.chunkBufferLayers()) view.layers.add(new Layer(type, new ArrayList<>()));
        try {
            for (RenderSection section : visible) {
                CompiledSection compiled = section.getCompiled();
                if (compiled == CompiledSection.UNCOMPILED || compiled == CompiledSection.EMPTY) continue;
                BlockPos origin = section.getOrigin();
                if (!include.test(SectionPos.asLong(origin))) continue;
                if (!(section instanceof TerrainPlacement slot)) continue;
                TerrainPlacement.Token placement = slot.lattice$placement();
                BlockPos anchor = origin.immutable();
                boolean kept = false;
                for (Layer layer : view.layers) {
                    if (compiled.isEmpty(layer.type)) continue;
                    VertexBuffer buffer = section.getBuffer(layer.type);
                    if (!(buffer instanceof TerrainBufferLease lease) || !lease.lattice$retainMesh()) continue;
                    layer.meshes.add(new Mesh(anchor, placement, buffer));
                    kept = true;
                }
                if (kept && ++view.count == limit) break;
            }
            return view;
        } catch (RuntimeException | Error failure) {
            view.close();
            throw failure;
        }
    }

    /** Number of nonempty sections held by this view. */
    public int sections() {
        return count;
    }

    /**
     * Draws the retained terrain using the native chunk shaders in a new reference frame.
     *
     * @param anchor source-world point corresponding to the origin of modelView
     * @param modelView transform from anchor-local coordinates to the destination camera
     * @param projection current camera projection
     */
    public void draw(Vec3 anchor, Matrix4f modelView, Matrix4f projection) {
        RenderSystem.assertOnRenderThread();
        for (Layer layer : layers) {
            if (layer.meshes.isEmpty()) continue;
            layer.type.setupRenderState();
            try {
                ShaderInstance shader = RenderSystem.getShader();
                if (shader == null || shader.CHUNK_OFFSET == null) continue;
                shader.setDefaultUniforms(VertexFormat.Mode.QUADS, modelView, projection, Minecraft.getInstance().getWindow());
                shader.apply();
                Uniform offset = shader.CHUNK_OFFSET;
                try {
                    int size = layer.meshes.size();
                    boolean reverse = layer.type == RenderType.translucent();
                    for (int i = 0; i < size; i++) {
                        Mesh mesh = layer.meshes.get(reverse ? size - 1 - i : i);
                        if (!mesh.placement.current()) continue;
                        BlockPos p = mesh.origin;
                        offset.set((float)(p.getX() - anchor.x), (float)(p.getY() - anchor.y), (float)(p.getZ() - anchor.z));
                        offset.upload();
                        mesh.buffer.bind();
                        mesh.buffer.draw();
                    }
                } finally {
                    offset.set(0f, 0f, 0f);
                    shader.clear();
                    VertexBuffer.unbind();
                }
            } finally {
                layer.type.clearRenderState();
            }
        }
    }

    /** Releases the mesh references. Multiple calls are safe. */
    @Override
    public void close() {
        if (layers.isEmpty()) return;
        VertexBufferRetirement.spread(() -> {
            for (Layer layer : layers) {
                for (Mesh mesh : layer.meshes) ((TerrainBufferLease)mesh.buffer).lattice$releaseMesh();
            }
        });
        layers.clear();
        count = 0;
    }
}

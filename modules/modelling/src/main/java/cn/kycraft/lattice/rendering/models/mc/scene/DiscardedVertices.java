package cn.kycraft.lattice.rendering.models.mc.scene;

import com.mojang.blaze3d.vertex.VertexConsumer;

/** Sink for geometry outside a capture pass's supported vertex formats. */
public enum DiscardedVertices implements VertexConsumer {
    /** Singleton vertex consumer that discards every submitted vertex attribute. */
    INSTANCE;

    @Override public VertexConsumer addVertex(float x, float y, float z) { return this; }
    @Override public VertexConsumer setColor(int red, int green, int blue, int alpha) { return this; }
    @Override public VertexConsumer setUv(float u, float v) { return this; }
    @Override public VertexConsumer setUv1(int u, int v) { return this; }
    @Override public VertexConsumer setUv2(int u, int v) { return this; }
    @Override public VertexConsumer setNormal(float normalX, float normalY, float normalZ) { return this; }
}

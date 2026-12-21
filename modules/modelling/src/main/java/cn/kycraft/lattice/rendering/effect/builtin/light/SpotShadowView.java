package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.rendering.lighting.LightBuffer;
import cn.kycraft.lattice.rendering.lighting.LightFrame;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4f;
import org.joml.Vector3d;

import java.nio.ByteBuffer;

/** One camera-relative projection shared by caster culling, solid depth and both glass layers. */
record SpotShadowView(Vec3 eye, Vector3d emitter, float range, Matrix4f modelView, Matrix4f projection,
                      FrustumIntersection frustum) {
    static SpotShadowView create(LightFrame frame, ByteBuffer data, int index, Vec3 eye) {
        Matrix4f projection = LightBuffer.spotProjection(data, index);
        Matrix4f modelView = LightBuffer.spotView(data, index);
        float range = data.getFloat(index * LightBuffer.BYTES_PER_LIGHT + 12);
        return new SpotShadowView(eye, frame.position(), range, modelView, projection,
                new FrustumIntersection(new Matrix4f(projection).mul(modelView)));
    }

    boolean intersects(AABB box) {
        return frustum.testAab((float) (box.minX - eye.x), (float) (box.minY - eye.y), (float) (box.minZ - eye.z),
                (float) (box.maxX - eye.x), (float) (box.maxY - eye.y), (float) (box.maxZ - eye.z));
    }
}

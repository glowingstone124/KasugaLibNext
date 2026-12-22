package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Writes an interpolated transform into a caller-provided destination.
 * Interior samples blend translation and extracted scale magnitudes linearly,
 * and rotation by quaternion spherical interpolation. The destination matrix
 * is composed as {@code translation * rotation * scale}.
 *
 * <p>{@link #lerpInto} reuses caller-owned working storage. {@link #lerp}
 * creates that storage for a one-off call.
 */
public final class TransformLerp {

    private TransformLerp() {}

    /**
     * Caller-owned working vectors and quaternions for {@link #lerpInto}.
     * Reuse one instance across sequential samples and give overlapping calls
     * separate instances. Interior samples overwrite these fields; endpoint
     * copies leave them unchanged.
     */
    public static final class Scratch {
        /** Translation extracted from the source transform. */
        public final Vector3f translationFrom = new Vector3f();
        /** Translation extracted from the destination endpoint. */
        public final Vector3f translationTo = new Vector3f();
        /** Interpolated translation used to rebuild the result. */
        public final Vector3f translation = new Vector3f();
        /** Normalized rotation extracted from the source transform. */
        public final Quaternionf rotationFrom = new Quaternionf();
        /** Normalized rotation extracted from the destination endpoint. */
        public final Quaternionf rotationTo = new Quaternionf();
        /** Interpolated rotation used to rebuild the result. */
        public final Quaternionf rotation = new Quaternionf();
        /** Scale magnitudes extracted from the source transform. */
        public final Vector3f scaleFrom = new Vector3f();
        /** Scale magnitudes extracted from the destination endpoint. */
        public final Vector3f scaleTo = new Vector3f();
        /** Interpolated scale magnitudes used to rebuild the result. */
        public final Vector3f scale = new Vector3f();
    }

    /**
     * Writes the interpolated transform and its normal matrix to {@code dest}.
     * Fractions at or below zero copy both matrices from {@code from}; fractions
     * at or above one copy both from {@code to}. Interior samples extract the
     * input components into {@code scratch} before rebuilding {@code dest},
     * so the destination may be either endpoint.
     *
     * @param from source transform at fraction zero
     * @param to destination endpoint at fraction one
     * @param alpha interpolation fraction
     * @param dest transform that receives the result
     * @param scratch reusable working storage owned by the caller
     */
    public static void lerpInto(Transform from, Transform to, float alpha, Transform dest, Scratch scratch) {
        if (alpha <= 0f) {
            dest.set(from);
            return;
        }
        if (alpha >= 1f) {
            dest.set(to);
            return;
        }
        Matrix4f mf = from.transform();
        Matrix4f mt = to.transform();

        mf.getTranslation(scratch.translationFrom);
        mt.getTranslation(scratch.translationTo);
        scratch.translationFrom.lerp(scratch.translationTo, alpha, scratch.translation);

        // getNormalizedRotation assumes an already unit-length basis. Authored and motion matrices
        // commonly carry scale, so strip that scale before normalizing the quaternion.
        mf.getUnnormalizedRotation(scratch.rotationFrom).normalize();
        mt.getUnnormalizedRotation(scratch.rotationTo).normalize();
        scratch.rotationFrom.slerp(scratch.rotationTo, alpha, scratch.rotation);

        scaleOf(mf, scratch.scaleFrom);
        scaleOf(mt, scratch.scaleTo);
        scratch.scaleFrom.lerp(scratch.scaleTo, alpha, scratch.scale);

        dest.setIdentity();
        dest.translate(scratch.translation);
        dest.mul(scratch.rotation);
        dest.scale(scratch.scale.x(), scratch.scale.y(), scratch.scale.z());
    }

    /**
     * Writes the same interpolation as {@link #lerpInto}, creating fresh
     * working storage for this call.
     *
     * @param from source transform at fraction zero
     * @param to destination endpoint at fraction one
     * @param alpha interpolation fraction
     * @param dest transform that receives the result
     */
    public static void lerp(Transform from, Transform to, float alpha, Transform dest) {
        lerpInto(from, to, alpha, dest, new Scratch());
    }

    private static void scaleOf(Matrix4f m, Vector3f dest) {
        dest.set(len(m.m00(), m.m10(), m.m20()), len(m.m01(), m.m11(), m.m21()), len(m.m02(), m.m12(), m.m22()));
    }

    private static float len(float x, float y, float z) {
        return (float) Math.sqrt(x * x + y * y + z * z);
    }
}

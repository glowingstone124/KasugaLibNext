package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop;

import cn.kycraft.lattice.rendering.models.uml.math.AffineDecomposition;
import cn.kycraft.lattice.rendering.models.uml.math.QuaternionHelper;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import lombok.Getter;
import lombok.Setter;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

@Getter
@Setter
public class PendingTransform {
    // Keep scratch off each bone. None of these values escape into the returned pose.
    private static final ThreadLocal<ConversionScratch> SCRATCH = ThreadLocal.withInitial(ConversionScratch::new);

    private static final class ConversionScratch {
        final AffineDecomposition factors = new AffineDecomposition();
        final Vector3f angles = new Vector3f();
        final Vector3d scale = new Vector3d();
        final Quaternionf rotation = new Quaternionf();
    }

    private float offsetX, offsetY, offsetZ;
    private float rotationX, rotationY, rotationZ;
    private float scaleX, scaleY, scaleZ;

    public PendingTransform() {
        this.scaleX = 1.0f;
        this.scaleY = 1.0f;
        this.scaleZ = 1.0f;
    }

    /** True when no offset, rotation or scale is pending — alloc-free hot-path check. */
    public boolean isIdentity() {
        return offsetX == 0f && offsetY == 0f && offsetZ == 0f
                && rotationX == 0f && rotationY == 0f && rotationZ == 0f
                && scaleX == 1f && scaleY == 1f && scaleZ == 1f;
    }

    public PendingTransform copy() {
        PendingTransform copy = new PendingTransform();
        copy.offsetX = offsetX;
        copy.offsetY = offsetY;
        copy.offsetZ = offsetZ;
        copy.rotationX = rotationX;
        copy.rotationY = rotationY;
        copy.rotationZ = rotationZ;
        copy.scaleX = scaleX;
        copy.scaleY = scaleY;
        copy.scaleZ = scaleZ;
        return copy;
    }

    public void scale(float x, float y, float z) {
        this.scaleX = x;
        this.scaleY = y;
        this.scaleZ = z;
    }

    public void scale(Vector3f vector) {
        this.scaleX = vector.x;
        this.scaleY = vector.y;
        this.scaleZ = vector.z;
    }

    public void rotate(float x, float y, float z) {
        this.rotationX = x;
        this.rotationY = y;
        this.rotationZ = z;
    }

    public void rotateDeg(float x, float y, float z) {
        this.rotationX = (float) Math.toRadians(x);
        this.rotationY = (float) Math.toRadians(y);
        this.rotationZ = (float) Math.toRadians(z);
    }

    public void rotate(Vector3f vector) {
        this.rotationX = vector.x;
        this.rotationY = vector.y;
        this.rotationZ = vector.z;
    }

    public void rotateDeg(Vector3f vector) {
        this.rotationX = (float) Math.toRadians(vector.x);
        this.rotationY = (float) Math.toRadians(vector.y);
        this.rotationZ = (float) Math.toRadians(vector.z);
    }

    /** Returns an independent transform with this translation, XYZ rotation and signed scale. */
    public Transform toTransform() {
        return toTransform(new Transform());
    }

    /** Overwrites both matrices of the caller's transform and returns it for reuse. */
    public Transform toTransform(Transform destination) {
        return apply(destination.setIdentity(), offsetX, offsetY, offsetZ, rotationX, rotationY, rotationZ,
                scaleX, scaleY, scaleZ);
    }

    /** Appends this pose with per-axis limits to the input transform, updating both matrices in place. */
    public Transform process(Transform input, TransformLimitation limitation) {
        float clampedOffsetX = limitation.getOffsetX().process(this.offsetX);
        float clampedOffsetY = limitation.getOffsetY().process(this.offsetY);
        float clampedOffsetZ = limitation.getOffsetZ().process(this.offsetZ);
        float clampedRotationX = limitation.getRotationX().process(this.rotationX);
        float clampedRotationY = limitation.getRotationY().process(this.rotationY);
        float clampedRotationZ = limitation.getRotationZ().process(this.rotationZ);
        float clampedScaleX = limitation.getScaleX().process(this.scaleX);
        float clampedScaleY = limitation.getScaleY().process(this.scaleY);
        float clampedScaleZ = limitation.getScaleZ().process(this.scaleZ);

        return apply(input, clampedOffsetX, clampedOffsetY, clampedOffsetZ,
                clampedRotationX, clampedRotationY, clampedRotationZ, clampedScaleX, clampedScaleY, clampedScaleZ);
    }

    private static Transform apply(Transform input, float tx, float ty, float tz,
                                   float rx, float ry, float rz, float sx, float sy, float sz) {
        if (tx != 0 || ty != 0 || tz != 0) input.translate(tx, ty, tz);
        if (rx != 0 || ry != 0 || rz != 0) {
            input.mul(QuaternionHelper.fromXYZAngle(rx, ry, rz, false, SCRATCH.get().rotation));
        }
        if (sx != 1 || sy != 1 || sz != 1) input.scale(sx, sy, sz);
        return input;
    }

    /**
     * Returns a new pose with translation, XYZ rotation in radians and signed scale.
     * For repeated sampling use {@link #setFromTransform(Transform)}. Equivalent transforms
     * may have different signs or angles. Use {@link AffineDecomposition} to retain shear.
     *
     * @throws IllegalArgumentException for non-affine inputs or shear above float roundoff
     */
    public static PendingTransform fromTransform(Transform transform) {
        return new PendingTransform().setFromTransform(transform);
    }

    /**
     * Overwrites and returns the destination. Callers keep ownership of both objects.
     * @throws IllegalArgumentException for non-affine inputs or shear above float roundoff
     */
    public static PendingTransform fromTransform(Transform transform, PendingTransform destination) {
        return destination.setFromTransform(transform);
    }

    /**
     * Extracts signed TRS into this pose, returning it for reuse. The first conversion on each
     * thread initializes private scratch storage. Validation failures leave the pose unchanged.
     *
     * @throws IllegalArgumentException for non-finite or projective matrices, or relative shear over 1e-6
     */
    public PendingTransform setFromTransform(Transform transform) {
        Matrix4f matrix = transform.transform();
        ConversionScratch scratch = SCRATCH.get();
        AffineDecomposition parts = scratch.factors.set(matrix);
        if (parts.hasShear(1e-6)) {
            throw new IllegalArgumentException("PendingTransform cannot represent shear. Use AffineDecomposition instead.");
        }

        Vector3f angles = parts.rotationXYZ(scratch.angles);
        Vector3d scale = parts.scale(scratch.scale);
        offsetX = matrix.m30();
        offsetY = matrix.m31();
        offsetZ = matrix.m32();
        rotationX = angles.x;
        rotationY = angles.y;
        rotationZ = angles.z;
        scaleX = (float) scale.x;
        scaleY = (float) scale.y;
        scaleZ = (float) scale.z;
        return this;
    }
}

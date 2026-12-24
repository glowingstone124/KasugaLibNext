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

/**
 * Mutable offset, Euler rotation and scale components for a transform that will be applied later.
 * Offsets start at zero, rotations are stored in radians, and scales start at one.
 * Compose these values into a new {@link Transform} with {@link #toTransform()} or apply them
 * to an existing transform with per-axis limits using {@link #process(Transform, TransformLimitation)}.
 * Read an affine pose into this object with {@link #setFromTransform(Transform)}; for a transform
 * containing shear, {@link AffineDecomposition} also exposes the off-diagonal factors.
 */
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

    /**
     * Creates an identity pending transform with zero offsets and rotation and unit scales.
     */
    public PendingTransform() {
        this.scaleX = 1.0f;
        this.scaleY = 1.0f;
        this.scaleZ = 1.0f;
    }

    /**
     * Checks the stored components without allocating a matrix.
     *
     * @return whether every offset and Euler angle equals zero and every scale equals one
     */
    public boolean isIdentity() {
        return offsetX == 0f && offsetY == 0f && offsetZ == 0f
                && rotationX == 0f && rotationY == 0f && rotationZ == 0f
                && scaleX == 1f && scaleY == 1f && scaleZ == 1f;
    }

    /**
     * Copies the stored offset, rotation and scale components.
     *
     * @return an independent pending transform with the same component values
     */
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

    /**
     * Replaces the stored scale factors.
     *
     * @param x the scale factor along the X axis
     * @param y the scale factor along the Y axis
     * @param z the scale factor along the Z axis
     */
    public void scale(float x, float y, float z) {
        this.scaleX = x;
        this.scaleY = y;
        this.scaleZ = z;
    }

    /**
     * Replaces the stored scale factors with the vector's current components.
     *
     * @param vector the X, Y and Z scale factors to copy
     */
    public void scale(Vector3f vector) {
        this.scaleX = vector.x;
        this.scaleY = vector.y;
        this.scaleZ = vector.z;
    }

    /**
     * Replaces the stored Euler angles.
     *
     * @param x the X-axis angle in radians
     * @param y the Y-axis angle in radians
     * @param z the Z-axis angle in radians
     */
    public void rotate(float x, float y, float z) {
        this.rotationX = x;
        this.rotationY = y;
        this.rotationZ = z;
    }

    /**
     * Replaces the stored Euler angles after converting degrees to radians.
     *
     * @param x the X-axis angle in degrees
     * @param y the Y-axis angle in degrees
     * @param z the Z-axis angle in degrees
     */
    public void rotateDeg(float x, float y, float z) {
        this.rotationX = (float) Math.toRadians(x);
        this.rotationY = (float) Math.toRadians(y);
        this.rotationZ = (float) Math.toRadians(z);
    }

    /**
     * Replaces the stored Euler angles with the vector's current components.
     *
     * @param vector the X, Y and Z angles in radians to copy
     */
    public void rotate(Vector3f vector) {
        this.rotationX = vector.x;
        this.rotationY = vector.y;
        this.rotationZ = vector.z;
    }

    /**
     * Replaces the stored Euler angles after converting the vector's components to radians.
     *
     * @param vector the X, Y and Z angles in degrees
     */
    public void rotateDeg(Vector3f vector) {
        this.rotationX = (float) Math.toRadians(vector.x);
        this.rotationY = (float) Math.toRadians(vector.y);
        this.rotationZ = (float) Math.toRadians(vector.z);
    }

    /**
     * Builds a transform from identity by composing the stored translation, rotation and scale in that order.
     *
     * @return a new transform built from the stored components
     * @throws IllegalArgumentException if a scale component is not finite
     */
    public Transform toTransform() {
        return toTransform(new Transform());
    }

    /**
     * Resets both matrices of the destination to identity and writes this pose as translation, XYZ rotation in radians, and signed scale.
     *
     * @param destination caller-owned transform to overwrite
     * @return the supplied destination
     * @throws IllegalArgumentException if a stored scale component is not finite
     */
    public Transform toTransform(Transform destination) {
        return apply(destination.setIdentity(), offsetX, offsetY, offsetZ, rotationX, rotationY, rotationZ,
                scaleX, scaleY, scaleZ);
    }

    /**
     * Resolves the nine components against their axis limits, then composes translation, rotation
     * and scale onto the supplied transform in that order. The stored pending components stay unchanged.
     *
     * @param input the transform to update in place
     * @param limitation the limit or locked value to use for each component
     * @return the same {@code input} transform after composition
     * @throws IllegalArgumentException if an active range is invalid or a resolved scale is not finite
     */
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
     * Creates a pose from the affine translation column, a right-handed XYZ rotation and signed scale. Equivalent decompositions may report different angle or scale signs; recomposition reproduces representable input matrices to float precision.
     *
     * @param transform transform whose position matrix is read
     * @return a new independent pose
     * @throws IllegalArgumentException if the matrix is non-finite or projective, or if its column-relative shear exceeds {@code 1e-6}
     */
    public static PendingTransform fromTransform(Transform transform) {
        return new PendingTransform().setFromTransform(transform);
    }

    /**
     * Extracts the same signed TRS components as {@link #fromTransform(Transform)} into an existing pose. Failed matrix validation preserves the destination’s previous values.
     *
     * @param transform transform whose position matrix is read
     * @param destination caller-owned pose to overwrite
     * @return the supplied destination
     * @throws IllegalArgumentException if the matrix is non-finite or projective, or if its column-relative shear exceeds {@code 1e-6}
     */
    public static PendingTransform fromTransform(Transform transform, PendingTransform destination) {
        return destination.setFromTransform(transform);
    }

    /**
     * Reads the JOML translation column ({@code m30}, {@code m31}, {@code m32}), XYZ angles in radians and signed scale into this pose. The first call on each thread initializes reusable conversion scratch. A failed validation leaves this pose unchanged.
     *
     * @param transform source of the affine position matrix
     * @return this pose for reuse
     * @throws IllegalArgumentException if the matrix is non-finite or projective, or if its column-relative shear exceeds {@code 1e-6}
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

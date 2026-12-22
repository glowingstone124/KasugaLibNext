package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import lombok.Getter;
import lombok.Setter;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Mutable offset, Euler rotation and scale components for a transform that will be applied later.
 * Offsets start at zero, rotations are stored in radians, and scales start at one.
 * Compose these values into a new {@link Transform} with {@link #toTransform()} or apply them
 * to an existing transform with per-axis limits using {@link #process(Transform, TransformLimitation)}.
 */
@Getter
@Setter
public class PendingTransform {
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
        Transform result = new Transform();
        result.translate(offsetX, offsetY, offsetZ);
        result.rotate(rotationX, rotationY, rotationZ, false);
        result.scale(scaleX, scaleY, scaleZ);
        return result;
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

        input.translate(clampedOffsetX, clampedOffsetY, clampedOffsetZ);
        if (clampedRotationX != 0 || clampedRotationY != 0 || clampedRotationZ != 0) {
            input.rotate(clampedRotationX, clampedRotationY, clampedRotationZ, false);
        }
        if (clampedScaleX != 1 || clampedScaleY != 1 || clampedScaleZ != 1) {
            input.scale(clampedScaleX, clampedScaleY, clampedScaleZ);
        }

        return input;
    }

    /**
     * Reads component values from the transform's 4&times;4 matrix.
     * The offsets come from {@code m03()}, {@code m13()} and {@code m23()}.
     * Rotation is read with {@link Matrix4f#getNormalizedRotation(Quaternionf)} and converted to XYZ
     * Euler angles in radians. The scale factors come from the diagonal of the transposed quaternion
     * rotation multiplied by the upper-left 3&times;3 basis.
     *
     * @param transform the source transform to read
     * @return a new pending transform containing the extracted components
     */
    public static PendingTransform fromTransform(Transform transform) {
        PendingTransform pt = new PendingTransform();
        Matrix4f mat = transform.transform();

        pt.offsetX = mat.m03();
        pt.offsetY = mat.m13();
        pt.offsetZ = mat.m23();

        Quaternionf q = mat.getNormalizedRotation(new Quaternionf());
        Vector3f euler = q.getEulerAnglesXYZ(new Vector3f());
        pt.rotationX = euler.x;
        pt.rotationY = euler.y;
        pt.rotationZ = euler.z;

        Matrix3f rotMat = new Matrix3f().set(q);
        Matrix3f upperLeft = new Matrix3f();
        mat.get3x3(upperLeft);
        Matrix3f rTranspose = new Matrix3f(rotMat).transpose();
        Matrix3f scaleMat = rTranspose.mul(upperLeft);

        pt.scaleX = scaleMat.m00;
        pt.scaleY = scaleMat.m11;
        pt.scaleZ = scaleMat.m22;

        return pt;
    }
}

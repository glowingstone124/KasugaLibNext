package cn.kycraft.lattice.rendering.models.uml.math;

import org.joml.*;

import java.lang.Math;
import java.util.Objects;

/**
 * A mutable pair of position and normal matrices for model geometry.
 * Apply the position matrix to points with {@link #apply(Vector3f)} or to directions
 * with {@link #applyDirection(Vector3f)}. Read or edit the paired normal matrix through {@link #normal()}.
 */
public class Transform {


    private final Matrix4f transform;
    private final Matrix3f normal;

    /**
     * Creates a transform backed by the supplied position and normal matrices.
     * The same mutable matrix objects are retained.
     *
     * @param transform the position matrix to retain
     * @param normal the normal matrix to retain
     */
    public Transform(Matrix4f transform, Matrix3f normal) {
        this.transform = transform;
        this.normal = normal;
    }

    /**
     * Creates a transform with independent identity position and normal matrices.
     */
    public Transform() {
        this.transform = new Matrix4f().identity();
        this.normal = new Matrix3f().identity();
    }

    /**
     * Applies the position matrix, including translation, to a point in place.
     *
     * @param vector the point to update
     * @return the same vector after transformation
     */
    public Vector3f apply(Vector3f vector) {
        return transform.transformPosition(vector);
    }

    /**
     * Applies the linear part of the position matrix to a direction in place.
     *
     * @param vector the direction to update
     * @return the same vector after transformation
     */
    public Vector3f applyDirection(Vector3f vector) {
        return transform.transformDirection(vector);
    }

    /**
     * Applies the inverse of the position matrix to a point in place.
     *
     * @param vector the point to update
     * @return the same vector after inverse transformation
     */
    public Vector3f applyInvert(Vector3f vector) {
        return invertTransform().transformPosition(vector);
    }

    /**
     * Copies the contents of both matrices.
     *
     * @return a transform with independently mutable copies of the position and normal matrices
     */
    public Transform copy() {
        return new Transform(new Matrix4f(transform), new Matrix3f(normal));
    }

    /**
     * Exposes the position matrix for direct reads or edits.
     *
     * @return this transform's live, mutable position matrix
     */
    public Matrix4f transform() {
        return transform;
    }

    /**
     * Copies and inverts the position matrix.
     *
     * @return a new matrix containing the inverse of the position matrix
     */
    public Matrix4f invertTransform() {
        return new Matrix4f(transform).invert();
    }

    /**
     * Copies and inverts the position and normal matrices independently.
     *
     * @return a new transform containing both inverses
     */
    public Transform invert() {
        return new Transform(invertTransform(), new Matrix3f(normal).invert());
    }

    /**
     * Exposes the paired normal matrix for direct reads or edits.
     *
     * @return this transform's live, mutable normal matrix
     */
    public Matrix3f normal() {
        return normal;
    }

    /**
     * Post-multiplies the two matrices by the corresponding matrices of {@code other} in place.
     *
     * @param other the right-hand transform
     * @return this transform after composition
     */
    public Transform mul(Transform other) {
        transform.mul(other.transform);
        normal.mul(other.normal);
        return this;
    }

    /**
     * Sets this transform to the product of {@code left} and {@code right}, in that order.
     * The position matrices and normal matrices are multiplied separately.
     *
     * @param left the left-hand transform
     * @param right the right-hand transform
     * @return this transform with both matrix products
     */
    public Transform setProduct(Transform left, Transform right) {
        left.transform.mul(right.transform, transform);
        left.normal.mul(right.normal, normal);
        return this;
    }

    /**
     * Copies the position and normal values from {@code other} into this transform's existing matrices.
     *
     * @param other the transform to copy
     * @return this transform with the copied matrix values
     */
    public Transform set(Transform other) {
        transform.set(other.transform);
        normal.set(other.normal);
        return this;
    }

    /**
     * Copies a position matrix and derives the normal matrix from its linear basis.
     * Uses the inverse transpose when finite, the basis cofactors otherwise, and identity
     * if the cofactors are also non-finite.
     *
     * @param value the position matrix to copy
     * @return this transform with the copied position matrix and derived normal matrix
     * @throws NullPointerException if {@code value} is {@code null}
     */
    public Transform set(Matrix4f value) {
        transform.set(Objects.requireNonNull(value, "value"));
        normal.set(value).invert().transpose();
        if (!normal.isFinite()) {
            normal.set(value).cofactor();
            if (!normal.isFinite()) normal.identity();
        }
        return this;
    }

    public Transform translate(float x, float y, float z) {
        transform.translate(x, y, z);
        return this;
    }

    public Transform translate(Vector3f vec) {
        transform.translate(vec);
        return this;
    }

    /**
     * Moves this transform in world space without changing its rotation or scale.
     *
     * <p>This differs from {@link #translate(Vector3f)}, which composes a local-space
     * translation and is therefore affected by the transform's current rotation and scale.</p>
     */
    public Transform translateWorld(Vector3f delta) {
        Objects.requireNonNull(delta, "delta");
        transform.setTranslation(
                transform.m30() + delta.x,
                transform.m31() + delta.y,
                transform.m32() + delta.z
        );
        return this;
    }

    /** Replaces only the world-space translation component. */
    public Transform setPosition(Vector3f position) {
        transform.setTranslation(Objects.requireNonNull(position, "position"));
        return this;
    }

    public Transform mul(Quaternionf quaternion) {
        transform.rotate(quaternion);
        normal.rotate(quaternion);
        return this;
    }

    public Transform rotate(float x, float y, float z, boolean degrees) {
        Quaternionf quaternion = QuaternionHelper.fromXYZAngle(x, y, z, degrees);
        return mul(quaternion);
    }

    public Transform rotate(Vector3f rotation, boolean degrees) {
        Quaternionf quaternionf = QuaternionHelper.fromXYZAngle(rotation.x(), rotation.y(), rotation.z(), degrees);
        return mul(quaternionf);
    }

    public Transform scale(float x, float y, float z) {
        if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z)) {
            throw new IllegalArgumentException("Scale components must be finite");
        }
        transform.scale(x, y, z);

        if (x == 0f || y == 0f || z == 0f) {
            // An inverse does not exist. Cofactors retain the surviving plane's normal;
            // normalize their magnitude in double precision before converting to floats.
            double nx = (double) y * z, ny = (double) x * z, nz = (double) x * y;
            double largest = Math.max(Math.abs(nx), Math.max(Math.abs(ny), Math.abs(nz)));
            if (largest > 0) normal.scale((float) (nx / largest), (float) (ny / largest), (float) (nz / largest));
            return this;
        }

        if (x == y && y == z) {
            if (x < 0) normal.scale(-1f);
            return this;
        }

        double magnitude = Math.cbrt(Math.abs((double) x * y * z));
        normal.scale((float) (magnitude / x), (float) (magnitude / y), (float) (magnitude / z));
        return this;
    }

    public Transform setIdentity() {
        transform.identity();
        normal.identity();
        return this;
    }

    public boolean isIdentity() {
        return close(transform.m00(), 1.0f) &&
                close(transform.m01(), 0.0f) &&
                close(transform.m02(), 0.0f) &&
                close(transform.m03(), 0.0f) &&
                close(transform.m10(), 0.0f) &&
                close(transform.m11(), 1.0f) &&
                close(transform.m12(), 0.0f) &&
                close(transform.m13(), 0.0f) &&
                close(transform.m20(), 0.0f) &&
                close(transform.m21(), 0.0f) &&
                close(transform.m22(), 1.0f) &&
                close(transform.m23(), 0.0f) &&
                close(transform.m30(), 0.0f) &&
                close(transform.m31(), 0.0f) &&
                close(transform.m32(), 0.0f) &&
                close(transform.m33(), 1.0f);
    }

    private static boolean close(float a, float b) {
        return Math.abs(a - b) < 1.0e-6f;
    }

    public static Matrix4f createScalingMatrix(float x, float y, float z) {
        Matrix4f scalingMatrix = new Matrix4f();
        scalingMatrix.m00(x);
        scalingMatrix.m11(y);
        scalingMatrix.m22(z);
        scalingMatrix.m33(1F);
        return scalingMatrix;
    }

    public static Matrix3f createScalingMatrix3f(float x, float y, float z) {
        Matrix3f scalingMatrix = new Matrix3f();
        scalingMatrix.m00(x);
        scalingMatrix.m11(y);
        scalingMatrix.m22(z);
        return scalingMatrix;
    }

    public static float fastInvCubeRoot(float pNumber) {
        int i = Float.floatToIntBits(pNumber);
        i = 1419967116 - i / 3;
        float f = Float.intBitsToFloat(i);
        f = 0.6666667F * f + 1.0F / (3.0F * f * f * pNumber);
        return 0.6666667F * f + 1.0F / (3.0F * f * f * pNumber);
    }

    public Vector3f getPosition() {
        return transform.getTranslation(new Vector3f());
    }

    public Quaternionf getRotation() {
        // Matrix4f#getNormalizedRotation assumes that the 3x3 basis already
        // has unit length. Model manifests and glTF roots commonly carry a
        // scale, so using it here leaks that scale into the quaternion and a
        // later translationRotate call applies an additional, pose-dependent
        // scale. getUnnormalizedRotation removes basis scale first.
        return transform.getUnnormalizedRotation(new Quaternionf()).normalize();
    }

    public DualQuaternion toDualQuaternion() {
        return new DualQuaternion(this.transform);
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof Transform trans)) return false;
        return Objects.equals(trans.transform, this.transform) &&
                Objects.equals(trans.normal, this.normal);
    }

    @Override
    public int hashCode() {
        return Objects.hash(transform, normal);
    }
}

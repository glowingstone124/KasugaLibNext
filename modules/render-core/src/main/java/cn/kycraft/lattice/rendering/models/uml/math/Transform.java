package cn.kycraft.lattice.rendering.models.uml.math;

import org.joml.*;

import java.lang.Math;
import java.util.Objects;

/**
 * A mutable pair of position and normal matrices for model geometry.
 * Apply the position matrix to points with {@link #apply(Vector3f)} or to directions
 * with {@link #applyDirection(Vector3f)}. Read or edit the paired normal matrix through {@link #normal()}.
 * For an affine transform JOML stores the translation in {@code m30}, {@code m31}
 * and {@code m32}. Mutating either exposed matrix does not recompute its partner.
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
     * The position matrix must be invertible for a meaningful result.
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
     * Copies and inverts the position matrix. The position matrix must be nonsingular
     * for an inverse to exist.
     *
     * @return a new matrix containing the inverse of the position matrix
     */
    public Matrix4f invertTransform() {
        return new Matrix4f(transform).invert();
    }

    /**
     * Copies and inverts the position and normal matrices independently. For both
     * results to be defined, both input matrices must be nonsingular.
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
     * Writes left × right directly into this transform, including its normal matrix.
     *
     * @param left the left-hand transform
     * @param right the right-hand transform
     * @return this transform with both products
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
     * Replaces this transform; singular bases use cofactors to keep collapsed geometry's normals finite.
     * A finite inverse transpose is used directly. If even the cofactor matrix is non-finite,
     * the normal matrix resets to identity.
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

    /**
     * Composes a local-space translation using this transform's current position basis.
     * This does not alter the normal matrix.
     *
     * @param x displacement along the local X axis
     * @param y displacement along the local Y axis
     * @param z displacement along the local Z axis
     * @return this transform after translation
     */
    public Transform translate(float x, float y, float z) {
        transform.translate(x, y, z);
        return this;
    }

    /**
     * Composes a local-space translation using the vector's current components.
     * The position basis converts the displacement to world space.
     *
     * @param vec the local displacement to read
     * @return this transform after translation
     */
    public Transform translate(Vector3f vec) {
        transform.translate(vec);
        return this;
    }

    /**
     * Moves this transform in world space without changing its rotation or scale.
     *
     * <p>This differs from {@link #translate(Vector3f)}, which composes a local-space
     * translation and is therefore affected by the transform's current rotation and scale.</p>
     *
     * @param delta displacement in world coordinates
     * @return this transform after translation
     * @throws NullPointerException if {@code delta} is {@code null}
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

    /**
     * Replaces only the world-space translation component.
     *
     * @param position the world-space translation to copy
     * @return this transform with the replacement translation
     * @throws NullPointerException if {@code position} is {@code null}
     */
    public Transform setPosition(Vector3f position) {
        transform.setTranslation(Objects.requireNonNull(position, "position"));
        return this;
    }

    /**
     * Post-multiplies the position and normal matrices by the same quaternion rotation.
     *
     * @param quaternion the rotation to compose
     * @return this transform after rotation
     */
    public Transform mul(Quaternionf quaternion) {
        transform.rotate(quaternion);
        normal.rotate(quaternion);
        return this;
    }

    /**
     * Post-multiplies both matrices by the Euler rotation product {@code Rx * Ry * Rz}.
     *
     * @param x angle about the X axis
     * @param y angle about the Y axis
     * @param z angle about the Z axis
     * @param degrees whether to interpret the angles as degrees rather than radians
     * @return this transform after rotation
     */
    public Transform rotate(float x, float y, float z, boolean degrees) {
        Quaternionf quaternion = QuaternionHelper.fromXYZAngle(x, y, z, degrees);
        return mul(quaternion);
    }

    /**
     * Post-multiplies both matrices by {@code Rx * Ry * Rz}, using angles read from the vector.
     *
     * @param rotation the X, Y and Z angles
     * @param degrees whether to interpret the angles as degrees rather than radians
     * @return this transform after rotation
     */
    public Transform rotate(Vector3f rotation, boolean degrees) {
        Quaternionf quaternionf = QuaternionHelper.fromXYZAngle(rotation.x(), rotation.y(), rotation.z(), degrees);
        return mul(quaternionf);
    }

    /**
     * Composes a local-space scale and adjusts the normal matrix.
     * When all factors are nonzero, the normal matrix uses inverse scales with a shared normalization factor.
     * One zero factor uses normalized cofactors for the surviving plane's normal. With two or more zero
     * factors, the normal matrix keeps its current value.
     *
     * @param x the scale factor along the local X axis
     * @param y the scale factor along the local Y axis
     * @param z the scale factor along the local Z axis
     * @return this transform after scaling
     * @throws IllegalArgumentException if any scale factor is not finite
     */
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

    /**
     * Resets both backing matrices to identity in place.
     *
     * @return this transform after the reset
     */
    public Transform setIdentity() {
        transform.identity();
        normal.identity();
        return this;
    }

    /**
     * Compares the position matrix with identity element by element. The normal
     * matrix is not considered.
     *
     * @return whether each position matrix element differs from identity by less than {@code 1e-6}
     */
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

    /**
     * Creates a homogeneous 4&times;4 matrix with scale factors along its diagonal.
     *
     * @param x scale along X
     * @param y scale along Y
     * @param z scale along Z
     * @return a new matrix with diagonal {@code (x, y, z, 1)}
     */
    public static Matrix4f createScalingMatrix(float x, float y, float z) {
        Matrix4f scalingMatrix = new Matrix4f();
        scalingMatrix.m00(x);
        scalingMatrix.m11(y);
        scalingMatrix.m22(z);
        scalingMatrix.m33(1F);
        return scalingMatrix;
    }

    /**
     * Creates a 3&times;3 matrix with scale factors along its diagonal.
     *
     * @param x scale along X
     * @param y scale along Y
     * @param z scale along Z
     * @return a new matrix with diagonal {@code (x, y, z)}
     */
    public static Matrix3f createScalingMatrix3f(float x, float y, float z) {
        Matrix3f scalingMatrix = new Matrix3f();
        scalingMatrix.m00(x);
        scalingMatrix.m11(y);
        scalingMatrix.m22(z);
        return scalingMatrix;
    }

    /**
     * Estimates the reciprocal cube root of a positive, finite input using a float approximation.
     * This method does not validate its argument.
     *
     * @param pNumber the positive finite input
     * @return an estimate of {@code 1 / cbrt(pNumber)}
     */
    public static float fastInvCubeRoot(float pNumber) {
        int i = Float.floatToIntBits(pNumber);
        i = 1419967116 - i / 3;
        float f = Float.intBitsToFloat(i);
        f = 0.6666667F * f + 1.0F / (3.0F * f * f * pNumber);
        return 0.6666667F * f + 1.0F / (3.0F * f * f * pNumber);
    }

    /**
     * Reads the world-space translation stored in the position matrix.
     *
     * @return a new vector containing the current translation
     */
    public Vector3f getPosition() {
        return transform.getTranslation(new Vector3f());
    }

    /**
     * Extracts the rotation from the position matrix with
     * {@link Matrix4f#getUnnormalizedRotation(Quaternionf)} and normalizes the result. This extracts a rotation, not a signed-scale
     * or shear decomposition.
     *
     * @return a new quaternion containing the extracted rotation
     */
    public Quaternionf getRotation() {
        // Matrix4f#getNormalizedRotation assumes that the 3x3 basis already
        // has unit length. Model manifests and glTF roots commonly carry a
        // scale, so using it here leaks that scale into the quaternion and a
        // later translationRotate call applies an additional, pose-dependent
        // scale. getUnnormalizedRotation removes basis scale first.
        return transform.getUnnormalizedRotation(new Quaternionf()).normalize();
    }

    /**
     * Encodes the extracted rotation and translation of the position matrix as a dual quaternion.
     * Scale, shear, and the separate normal matrix are not encoded as independent components.
     *
     * @return a new dual quaternion for the rotation and translation
     */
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

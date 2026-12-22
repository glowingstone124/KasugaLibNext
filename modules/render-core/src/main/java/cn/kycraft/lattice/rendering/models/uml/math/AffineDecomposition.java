package cn.kycraft.lattice.rendering.models.uml.math;

import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Affine QR factorization: translation times a proper rotation times an upper triangular matrix.
 * The diagonal is signed scale. The entries above it are raw XY, XZ and YZ shear coefficients,
 * not ratios, so reconstruction never divides by a possibly zero scale.
 * Full-rank reflections put the negative sign on Z. Singular bases have no unique rotation.
 * Keep a separate mutable destination for each concurrent conversion.
 */
public final class AffineDecomposition {
    private float tx, ty, tz;
    private final Matrix3d rotation = new Matrix3d();
    private double sx = 1, sy = 1, sz = 1;
    private double xy, xz, yz;
    // Compare squared cross products relative to the squared lengths of their operands.
    private static final double PARALLEL_THRESHOLD = 1e-24;

    /** Creates reusable factors initialized to the identity transform. */
    public AffineDecomposition() {}

    /**
     * Returns independent factors for a finite affine matrix, including rank-deficient matrices.
     * Prefer {@link #set(Matrix4fc)} when converting a stream of matrices.
     */
    public static AffineDecomposition from(Matrix4fc matrix) {
        return new AffineDecomposition().set(matrix);
    }

    /**
     * Overwrites and returns the caller's destination. The source can be reused immediately.
     *
     * @throws IllegalArgumentException if the matrix is non-finite or projective
     */
    public static AffineDecomposition decompose(Matrix4fc matrix, AffineDecomposition destination) {
        return destination.set(matrix);
    }

    /**
     * Reuses these factors for the next matrix. Returns this object and keeps the previous
     * values on input validation failure.
     *
     * @throws IllegalArgumentException if the matrix is non-finite or projective
     */
    public AffineDecomposition set(Matrix4fc matrix) {
        if (!matrix.isFinite() || matrix.m03() != 0 || matrix.m13() != 0
                || matrix.m23() != 0 || matrix.m33() != 1) {
            throw new IllegalArgumentException("Expected a finite affine matrix");
        }
        tx = matrix.m30();
        ty = matrix.m31();
        tz = matrix.m32();
        factor(matrix);
        return this;
    }

    private void factor(Matrix4fc matrix) {
        double ax = matrix.m00(), ay = matrix.m01(), az = matrix.m02();
        double bx = matrix.m10(), by = matrix.m11(), bz = matrix.m12();
        double cx = matrix.m20(), cy = matrix.m21(), cz = matrix.m22();
        if (ay == 0 && az == 0 && bx == 0 && bz == 0 && cx == 0 && cy == 0
                && ax >= 0 && by >= 0 && cz >= 0) {
            rotation.identity();
            sx = ax;
            sy = by;
            sz = cz;
            xy = xz = yz = 0;
            return;
        }

        // Build the orthonormal columns X, Y, Z directly in the result matrix.
        Matrix3d q = rotation;
        double lengthA2 = ax * ax + ay * ay + az * az;
        if (lengthA2 == 0) {
            completeFirstAxis(bx, by, bz, cx, cy, cz);
        } else {
            double inverse = 1 / Math.sqrt(lengthA2);
            q.setColumn(0, ax * inverse, ay * inverse, az * inverse);
        }

        // For independent A and B use Y = normalize((X cross B) cross X).
        double nx = q.m01 * bz - q.m02 * by;
        double ny = q.m02 * bx - q.m00 * bz;
        double nz = q.m00 * by - q.m01 * bx;
        if (nx * nx + ny * ny + nz * nz > PARALLEL_THRESHOLD * (bx * bx + by * by + bz * bz)) {
            setSecondAxis(ny * q.m02 - nz * q.m01, nz * q.m00 - nx * q.m02, nx * q.m01 - ny * q.m00);
        } else {
            completeSecondAxis(cx, cy, cz);
        }
        q.setColumn(2, q.m01 * q.m12 - q.m02 * q.m11, q.m02 * q.m10 - q.m00 * q.m12,
                q.m00 * q.m11 - q.m01 * q.m10);

        // R = Q^T M. Only the six entries on and above the diagonal survive.
        sx = q.m00 * ax + q.m01 * ay + q.m02 * az;
        sy = q.m10 * bx + q.m11 * by + q.m12 * bz;
        sz = q.m20 * cx + q.m21 * cy + q.m22 * cz;
        xy = q.m00 * bx + q.m01 * by + q.m02 * bz;
        xz = q.m00 * cx + q.m01 * cy + q.m02 * cz;
        yz = q.m10 * cx + q.m11 * cy + q.m12 * cz;
    }

    // With A missing, X must be perpendicular to both surviving columns.
    private void completeFirstAxis(double bx, double by, double bz, double cx, double cy, double cz) {
        double lengthB2 = bx * bx + by * by + bz * bz;
        double lengthC2 = cx * cx + cy * cy + cz * cz;
        double x = by * cz - bz * cy, y = bz * cx - bx * cz, z = bx * cy - by * cx;
        double length2 = x * x + y * y + z * z;
        if (length2 > PARALLEL_THRESHOLD * lengthB2 * lengthC2) {
            double inverse = 1 / Math.sqrt(length2);
            rotation.setColumn(0, x * inverse, y * inverse, z * inverse);
        } else if (lengthB2 > 0) {
            perpendicular(0, bx, by, bz);
        } else if (lengthC2 > 0) {
            perpendicular(0, cx, cy, cz);
        } else {
            rotation.setColumn(0, 1, 0, 0);
        }
    }

    // With B parallel to X, choose Y along C cross X, or any perpendicular for rank one.
    private void completeSecondAxis(double cx, double cy, double cz) {
        double x = rotation.m00, y = rotation.m01, z = rotation.m02;
        double u = cy * z - cz * y, v = cz * x - cx * z, w = cx * y - cy * x;
        if (u * u + v * v + w * w > PARALLEL_THRESHOLD * (cx * cx + cy * cy + cz * cz)) {
            setSecondAxis(u, v, w);
        } else {
            perpendicular(1, x, y, z);
        }
    }

    private void setSecondAxis(double x, double y, double z) {
        double inverse = 1 / Math.sqrt(x * x + y * y + z * z);
        rotation.setColumn(1, x * inverse, y * inverse, z * inverse);
    }

    private void perpendicular(int column, double x, double y, double z) {
        if (Math.abs(x) > Math.abs(y)) {
            double inverse = 1 / Math.sqrt(x * x + z * z);
            rotation.setColumn(column, -z * inverse, 0, x * inverse);
        } else {
            double inverse = 1 / Math.sqrt(y * y + z * z);
            rotation.setColumn(column, 0, z * inverse, -y * inverse);
        }
    }

    /** Returns an independent copy of the translation column. */
    public Vector3f translation() { return translation(new Vector3f()); }

    /** Copies the translation into the supplied vector and returns it. */
    public Vector3f translation(Vector3f destination) { return destination.set(tx, ty, tz); }

    /** Returns an independent copy of the right-handed rotation basis. */
    public Matrix3d rotation() { return rotation(new Matrix3d()); }

    /** Copies the rotation basis into the supplied matrix and returns it. */
    public Matrix3d rotation(Matrix3d destination) { return destination.set(rotation); }

    /** Returns an independent copy of the signed diagonal. */
    public Vector3d scale() { return scale(new Vector3d()); }

    /** Copies the signed diagonal into the supplied vector and returns it. */
    public Vector3d scale(Vector3d destination) { return destination.set(sx, sy, sz); }

    /** Returns an independent copy of the raw XY, XZ and YZ coefficients. */
    public Vector3d shear() { return shear(new Vector3d()); }

    /** Copies the raw XY, XZ and YZ coefficients into the supplied vector and returns it. */
    public Vector3d shear(Vector3d destination) { return destination.set(xy, xz, yz); }

    /** Tests off-diagonal terms relative to their own column's length for a finite nonnegative tolerance. */
    public boolean hasShear(double tolerance) {
        if (!Double.isFinite(tolerance) || tolerance < 0) throw new IllegalArgumentException("Invalid tolerance");
        if (tolerance >= 1) return false;
        // Inputs are floats. Even the largest squared column length fits comfortably in a double.
        double limit = tolerance * tolerance;
        double xy2 = xy * xy;
        double last2 = xz * xz + yz * yz;
        return xy2 > limit * (sy * sy + xy2)
                || last2 > limit * (sz * sz + last2);
    }

    /** Returns XYZ angles in radians. At either pole the remaining rotation is folded into X. */
    public Vector3f rotationXYZ() {
        return rotationXYZ(new Vector3f());
    }

    /** Writes XYZ angles in radians into the supplied vector and returns it. */
    public Vector3f rotationXYZ(Vector3f destination) {
        double cosY = Math.sqrt(rotation.m00 * rotation.m00 + rotation.m10 * rotation.m10);
        float y = (float) Math.atan2(rotation.m20, cosY);
        if (cosY < 1e-7) {
            return destination.set((float) Math.atan2(rotation.m12, rotation.m11), y, 0);
        }
        return destination.set((float) Math.atan2(-rotation.m21, rotation.m22), y,
                (float) Math.atan2(-rotation.m10, rotation.m00));
    }

    /** Reconstructs a new position matrix with all three shear coefficients. */
    public Matrix4f toMatrix() {
        return toMatrix(new Matrix4f());
    }

    /** Overwrites and returns the supplied position matrix, retaining shear. */
    public Matrix4f toMatrix(Matrix4f destination) {
        return compose(tx, ty, tz, rotation, sx, sy, sz, xy, xz, yz, destination);
    }

    /**
     * Builds a matrix from independently editable factors. Shear stores the raw upper
     * triangle in XY, XZ, YZ order and remains meaningful even with zero diagonal entries.
     */
    public static Matrix4f compose(Vector3fc translation, Matrix3dc rotation, Vector3dc scale, Vector3dc shear) {
        return compose(translation, rotation, scale, shear, new Matrix4f());
    }

    /** Writes translation times rotation times the upper triangular factor into destination and returns it. */
    public static Matrix4f compose(Vector3fc translation, Matrix3dc rotation, Vector3dc scale, Vector3dc shear,
                                   Matrix4f destination) {
        return compose(translation.x(), translation.y(), translation.z(), rotation,
                scale.x(), scale.y(), scale.z(), shear.x(), shear.y(), shear.z(), destination);
    }

    private static Matrix4f compose(float tx, float ty, float tz, Matrix3dc rotation,
                                    double sx, double sy, double sz, double xy, double xz, double yz,
                                    Matrix4f destination) {
        return destination.set(
                (float) (rotation.m00() * sx),
                (float) (rotation.m01() * sx),
                (float) (rotation.m02() * sx), 0,
                (float) (rotation.m00() * xy + rotation.m10() * sy),
                (float) (rotation.m01() * xy + rotation.m11() * sy),
                (float) (rotation.m02() * xy + rotation.m12() * sy), 0,
                (float) (rotation.m00() * xz + rotation.m10() * yz + rotation.m20() * sz),
                (float) (rotation.m01() * xz + rotation.m11() * yz + rotation.m21() * sz),
                (float) (rotation.m02() * xz + rotation.m12() * yz + rotation.m22() * sz), 0,
                tx, ty, tz, 1);
    }

    /** Rebuilds the position and normal matrices using the standard Transform conventions. */
    public Transform toTransform() {
        return toTransform(new Transform());
    }

    /** Replaces the supplied transform's position and normal matrices and returns the same transform. */
    public Transform toTransform(Transform destination) {
        return destination.set(toMatrix(destination.transform()));
    }
}

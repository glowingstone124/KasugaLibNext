package cn.kycraft.lattice.rendering.models.uml.math;

import org.joml.Matrix3d;
import org.joml.Matrix3dc;
import org.joml.Matrix4d;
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
 */
public final class AffineDecomposition {
    private final Vector3f translation;
    private final Matrix3d rotation;
    private final Vector3d scale;
    private final Vector3d shear;

    private AffineDecomposition(Matrix4fc matrix) {
        translation = matrix.getTranslation(new Vector3f());
        Vector3d a = new Vector3d(matrix.m00(), matrix.m01(), matrix.m02());
        Vector3d b = new Vector3d(matrix.m10(), matrix.m11(), matrix.m12());
        Vector3d c = new Vector3d(matrix.m20(), matrix.m21(), matrix.m22());

        // Complete missing axes from the surviving columns before choosing arbitrary directions.
        Vector3d x = firstAxis(a, b, c);
        Vector3d z = x.cross(b, new Vector3d());
        if (parallel(z, b)) {
            Vector3d normal = x.cross(c, new Vector3d());
            z = parallel(normal, c) ? perpendicular(x) : normal.cross(x);
        }
        z.normalize();
        Vector3d y = z.cross(x, new Vector3d()).normalize();
        x.cross(y, z).normalize();
        rotation = new Matrix3d(x, y, z);
        scale = new Vector3d(x.dot(a), y.dot(b), z.dot(c));
        shear = new Vector3d(x.dot(b), x.dot(c), y.dot(c));
    }

    /** Decomposes a finite affine matrix, including rank-deficient matrices. */
    public static AffineDecomposition from(Matrix4fc matrix) {
        if (!matrix.isFinite() || matrix.m03() != 0 || matrix.m13() != 0
                || matrix.m23() != 0 || matrix.m33() != 1) {
            throw new IllegalArgumentException("Expected a finite affine matrix");
        }
        return new AffineDecomposition(matrix);
    }

    private static Vector3d firstAxis(Vector3d a, Vector3d b, Vector3d c) {
        if (a.lengthSquared() != 0) return new Vector3d(a).normalize();
        if (b.lengthSquared() == 0) {
            return c.lengthSquared() == 0 ? new Vector3d(1, 0, 0) : perpendicular(c);
        }
        Vector3d normal = new Vector3d(b).normalize().cross(c);
        return parallel(normal, c) ? perpendicular(b) : normal.normalize();
    }

    // The cross product's first operand is a unit vector. Compare relative to the other axis.
    private static boolean parallel(Vector3d cross, Vector3d axis) {
        return cross.lengthSquared() <= 1e-24 * axis.lengthSquared();
    }

    private static Vector3d perpendicular(Vector3d v) {
        if (Math.abs(v.x) > Math.abs(v.y)) return new Vector3d(-v.z, 0, v.x).normalize();
        return new Vector3d(0, v.z, -v.y).normalize();
    }

    public Vector3f translation() { return new Vector3f(translation); }
    public Matrix3d rotation() { return new Matrix3d(rotation); }
    public Vector3d scale() { return new Vector3d(scale); }
    public Vector3d shear() { return new Vector3d(shear); }

    /** Tests off-diagonal terms relative to their own column's length. */
    public boolean hasShear(double tolerance) {
        if (!Double.isFinite(tolerance) || tolerance < 0) throw new IllegalArgumentException("Invalid tolerance");
        double yz = Math.hypot(shear.y, shear.z);
        return Math.abs(shear.x) > tolerance * Math.hypot(scale.y, shear.x)
                || yz > tolerance * Math.hypot(scale.z, yz);
    }

    /** XYZ angles in radians. At either pole fold the remaining rotation into X. */
    public Vector3f rotationXYZ() {
        double cosY = Math.hypot(rotation.m00, rotation.m10);
        double y = Math.atan2(rotation.m20, cosY);
        if (cosY < 1e-7) {
            return new Vector3f((float) Math.atan2(rotation.m12, rotation.m11), (float) y, 0);
        }
        return new Vector3f((float) Math.atan2(-rotation.m21, rotation.m22), (float) y,
                (float) Math.atan2(-rotation.m10, rotation.m00));
    }

    /** Reconstructs the position matrix with all three shear coefficients. */
    public Matrix4f toMatrix() {
        return compose(translation, rotation, scale, shear);
    }

    /**
     * Builds a matrix from independently editable factors. Shear stores the raw upper
     * triangle in XY, XZ, YZ order and remains meaningful even with zero diagonal entries.
     */
    public static Matrix4f compose(Vector3fc translation, Matrix3dc rotation, Vector3dc scale, Vector3dc shear) {
        Matrix4d upper = new Matrix4d().scaling(scale).m10(shear.x()).m20(shear.y()).m21(shear.z());
        return new Matrix4f(new Matrix4d().set(rotation)
                .setTranslation(translation.x(), translation.y(), translation.z()).mul(upper));
    }

    /** Rebuilds the position and normal matrices using the standard Transform conventions. */
    public Transform toTransform() {
        return new Transform().set(toMatrix());
    }
}

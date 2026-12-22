package cn.kycraft.lattice.rendering.models.uml.math;

import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class AffineDecompositionTest {
    @Test
    void exposesRawShearAndRebuildsNormals() {
        Matrix4f matrix = new Matrix4f().translation(1, 2, 3).scale(2, 3, -4)
                .m10(0.5f).m20(-2f).m21(1.25f);
        AffineDecomposition parts = AffineDecomposition.from(matrix);
        assertTrue(parts.hasShear(1e-6));
        assertEquals(new Vector3d(0.5, -2, 1.25), parts.shear());
        assertEquals(new Vector3d(2, 3, -4), parts.scale());
        assertTrue(matrix.equals(parts.toMatrix(), 1e-6f));
        assertTrue(new Transform().set(matrix).normal().equals(parts.toTransform().normal(), 1e-6f));
    }

    @Test
    void editsShearWithoutChangingTheSource() {
        AffineDecomposition parts = AffineDecomposition.from(new Matrix4f().translation(1, 2, 3));
        Vector3d shear = parts.shear().set(0.5, -1, 2);
        Matrix4f edited = AffineDecomposition.compose(parts.translation(), parts.rotation(), parts.scale(), shear);
        assertTrue(new Matrix4f().translation(1, 2, 3).m10(0.5f).m20(-1).m21(2).equals(edited, 1e-6f));
        assertFalse(parts.hasShear(0));
    }

    @Test
    void handlesDependentColumnsAndSingularShear() {
        check(new Matrix4f().scaling(0, 0, 0).m10(1).m20(-2));
        check(new Matrix4f().scaling(1, 0, 0).m10(2).m20(-1).m21(3));
        check(new Matrix4f().scaling(0, 0, 0));
        check(new Matrix4f().scaling(1, 2, 3).rotateXYZ(0.3f, -0.7f, 1.2f));
    }

    @Test
    void roundTripsRandomAffineMatrices() {
        Random random = new Random(150);
        for (int i = 0; i < 2000; i++) {
            Matrix4f matrix = new Matrix4f();
            for (int column = 0; column < 4; column++) {
                for (int row = 0; row < 3; row++) {
                    matrix.set(column, row, random.nextFloat(-4, 4));
                }
            }
            check(matrix);
        }
    }

    private static void check(Matrix4f matrix) {
        AffineDecomposition parts = AffineDecomposition.from(matrix);
        assertEquals(1, parts.rotation().determinant(), 1e-12);
        assertTrue(matrix.equals(parts.toMatrix(), 1e-5f), matrix::toString);
        assertTrue(parts.toTransform().normal().isFinite());
    }

    @Test
    void rejectsProjectiveAndNonFiniteInputs() {
        assertThrows(IllegalArgumentException.class, () -> AffineDecomposition.from(new Matrix4f().m03(1)));
        assertThrows(IllegalArgumentException.class, () -> AffineDecomposition.from(new Matrix4f().m30(Float.NaN)));
    }
}

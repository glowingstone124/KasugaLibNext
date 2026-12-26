package cn.kycraft.lattice.rendering.models.uml.math;

import org.joml.Matrix3d;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector3f;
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

    @Test
    void overwritesEveryFactorAndBothOutputMatrices() {
        AffineDecomposition factors = new AffineDecomposition();
        Matrix4f matrix = new Matrix4f().m03(2);
        Transform output = new Transform().rotate(1, 2, 3, false);
        assertEquals(new Matrix4f(), factors.toMatrix());
        Matrix4f sheared = new Matrix4f().translation(2, 3, 4).scale(-1, 2, 3).m10(1).m21(3);
        Matrix4f collapsed = new Matrix4f().scaling(0, 0, 0).m10(1).m20(-2);
        for (Matrix4f source : new Matrix4f[]{sheared, collapsed, new Matrix4f(), sheared}) {
            assertSame(factors, AffineDecomposition.decompose(source, factors));
            assertSame(matrix, factors.toMatrix(matrix));
            assertTrue(source.equals(matrix, 1e-6f));
            assertSame(output, factors.toTransform(output));
            assertTrue(source.equals(output.transform(), 1e-6f));
            assertTrue(new Transform().set(source).normal().equals(output.normal(), 1e-6f));
        }
        assertThrows(IllegalArgumentException.class, () -> factors.set(new Matrix4f().m23(1)));
        assertTrue(sheared.equals(factors.toMatrix(), 1e-6f));
    }

    @Test
    void copiesComponentsIntoEditableDestinationsWithoutAliasing() {
        Matrix4f source = new Matrix4f().translation(1, 2, 3).rotateXYZ(0.2f, 0.1f, 0.4f).m20(2);
        AffineDecomposition parts = AffineDecomposition.from(source);
        Vector3f position = new Vector3f();
        Vector3f angles = new Vector3f();
        Matrix3d rotation = new Matrix3d();
        Vector3d scale = new Vector3d();
        Vector3d shear = new Vector3d();
        assertSame(position, parts.translation(position));
        assertSame(angles, parts.rotationXYZ(angles));
        assertEquals(parts.rotationXYZ(), angles);
        assertSame(rotation, parts.rotation(rotation));
        assertSame(scale, parts.scale(scale));
        assertSame(shear, parts.shear(shear));
        Matrix4f result = new Matrix4f();
        assertSame(result, AffineDecomposition.compose(position, rotation, scale, shear, result));
        assertTrue(source.equals(result, 1e-6f));
        position.zero();
        rotation.zero();
        scale.zero();
        shear.zero();
        assertTrue(source.equals(parts.toMatrix(), 1e-6f));
    }

    @Test
    void diagonalFastPathClearsShearAndKeepsReflectionOnTheSignedPath() {
        AffineDecomposition parts = AffineDecomposition.from(new Matrix4f().m10(0.75f).m20(-2));
        Matrix4f diagonal = new Matrix4f().translation(1, 2, 3).scale(0, 4, 2);
        parts.set(diagonal);
        assertFalse(parts.hasShear(0));
        assertEquals(new Matrix3d(), parts.rotation());
        assertEquals(diagonal, parts.toMatrix());

        Matrix4f reflection = new Matrix4f().scaling(-1, 2, 3);
        parts.set(reflection);
        assertEquals(new Vector3d(1, 2, -3), parts.scale());
        assertEquals(1, parts.rotation().determinant(), 1e-12);
        assertTrue(reflection.equals(parts.toMatrix(), 1e-6f));
    }

    @Test
    void shearThresholdIsRelativeToTheAffectedColumn() {
        AffineDecomposition parts = new AffineDecomposition();
        for (float magnitude : new float[]{1e-20f, 1f, 1e20f}) {
            Matrix4f matrix = new Matrix4f().scaling(1, magnitude, magnitude);
            parts.set(matrix.m10(0.5e-6f * magnitude));
            assertFalse(parts.hasShear(1e-6));
            parts.set(matrix.m20(0.8e-6f * magnitude).m21(0.8e-6f * magnitude));
            assertTrue(parts.hasShear(1e-6));
        }
    }
}

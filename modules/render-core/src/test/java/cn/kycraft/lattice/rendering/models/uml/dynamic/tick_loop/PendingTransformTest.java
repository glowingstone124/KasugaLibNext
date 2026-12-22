package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PendingTransformTest {
    @Test
    void fromTransformPreservesTranslationOnEveryAxis() {
        Vector3f translation = new Vector3f(2f, -3f, 4f);
        Transform original = new Transform().translate(translation);

        PendingTransform pending = PendingTransform.fromTransform(original);

        assertEquals(translation, pending.toTransform().getPosition());
    }

    @Test
    void fromTransformRoundTripsTranslatedRigidTransform() {
        Transform original = new Transform().translate(-6f, 0.75f, 3.25f)
                .rotate(0.14f, 0.30f, -0.52f, false);

        Transform roundTrip = PendingTransform.fromTransform(original).toTransform();

        assertTrue(original.transform().equals(roundTrip.transform(), 1e-5f),
                () -> "Expected matrix:\n" + original.transform() + "\nRound-trip matrix:\n" + roundTrip.transform());
    }

    @Test
    void fromTransformRoundTripsRotationWithNonUniformScale() {
        Transform original = new Transform().translate(2f, -3f, 4f)
                .rotate(0.4f, -0.7f, 1.1f, false)
                .scale(2f, 0.5f, 3f);

        Transform roundTrip = PendingTransform.fromTransform(original).toTransform();

        assertTrue(original.transform().equals(roundTrip.transform(), 1e-5f),
                () -> "Expected matrix:\n" + original.transform() + "\nRound-trip matrix:\n" + roundTrip.transform());
    }

    @Test
    void fromTransformKeepsTranslationAndScaleWhenAnAxisCollapses() {
        Transform original = new Transform().translate(2f, -3f, 4f).scale(2f, 0f, 3f);

        Transform roundTrip = PendingTransform.fromTransform(original).toTransform();

        assertTrue(roundTrip.transform().isFinite());
        assertTrue(original.transform().equals(roundTrip.transform(), 1e-5f));
    }

    @Test
    void roundTripsAllScaleSignsAndCollapsedAxesAtBothPoles() {
        float[] scales = {-2f, 0f, 0.5f, 1e-8f};
        for (float pitch : new float[]{-90f, -89.999f, 0f, 37f, 89.999f, 90f}) {
            for (float x : scales) {
                for (float y : scales) {
                    for (float z : scales) {
                        check(new Transform().translate(2, -3, 4).rotate(23, pitch, 63, true).scale(x, y, z));
                    }
                }
            }
        }
    }

    @Test
    void roundTripsRandomSignedTransforms() {
        Random random = new Random(150);
        for (int i = 0; i < 5000; i++) {
            check(new Transform().translate(1, 3, -2)
                    .rotate(random.nextFloat(-180, 180), random.nextFloat(-180, 180),
                            random.nextFloat(-180, 180), true)
                    .scale(random.nextFloat(-4, 4), random.nextFloat(-4, 4), random.nextFloat(-4, 4)));
        }
    }

    private static void check(Transform original) {
        PendingTransform parts = PendingTransform.fromTransform(original);
        Transform rebuilt = parts.toTransform();
        assertTrue(original.transform().equals(rebuilt.transform(), 1e-5f),
                () -> "Expected:\n" + original.transform() + "Actual:\n" + rebuilt.transform());
        Transform processed = parts.process(new Transform(), new TransformLimitation());
        assertTrue(original.transform().equals(processed.transform(), 1e-5f));
    }

    @Test
    void rejectsShearFromParentScaleAndChildRotation() {
        Transform sheared = new Transform().scale(1, 2, 3).rotate(0, 0, 45, true);
        assertThrows(IllegalArgumentException.class, () -> PendingTransform.fromTransform(sheared));
    }

    @Test
    void reusesPoseAndBothMatricesAcrossSingularReflectedAndIdentityInputs() {
        PendingTransform pose = new PendingTransform();
        Transform output = new Transform().translate(7, 8, 9).scale(2, 3, 4);
        Transform reflected = new Transform().translate(-2, 3, 4).rotate(25, 90, 31, true).scale(-1, 2, 3);
        Transform collapsed = new Transform().rotate(1, 2, 3, false).scale(0, 2, 0);
        PendingTransform snapshot = PendingTransform.fromTransform(reflected);
        for (Transform source : new Transform[]{reflected, collapsed, new Transform(), reflected, new Transform()}) {
            assertSame(pose, PendingTransform.fromTransform(source, pose));
            assertSame(output, pose.toTransform(output));
            assertTrue(source.transform().equals(output.transform(), 1e-5f));
            Transform expected = new Transform().translate(pose.getOffsetX(), pose.getOffsetY(), pose.getOffsetZ())
                    .rotate(pose.getRotationX(), pose.getRotationY(), pose.getRotationZ(), false)
                    .scale(pose.getScaleX(), pose.getScaleY(), pose.getScaleZ());
            assertTrue(expected.normal().equals(output.normal(), 1e-5f));
        }
        assertTrue(pose.isIdentity());
        assertTrue(reflected.transform().equals(snapshot.toTransform().transform(), 1e-5f));
    }

    @Test
    void invalidInputKeepsLastPoseAndSubsequentExtractionRecovers() {
        Transform source = new Transform().translate(1, 2, 3).rotate(1, 2, 3, false);
        PendingTransform pose = PendingTransform.fromTransform(source);
        Transform sheared = new Transform().scale(1, 2, 3).rotate(0, 0, 45, true);
        assertThrows(IllegalArgumentException.class, () -> pose.setFromTransform(sheared));
        assertTrue(source.transform().equals(pose.toTransform().transform(), 1e-5f));
        assertSame(pose, pose.setFromTransform(new Transform()));
        assertTrue(pose.isIdentity());
    }

    @Test
    void processAppendsClampedComponentsToExistingPositionAndNormal() {
        PendingTransform pose = new PendingTransform();
        pose.setOffsetX(4);
        pose.rotate(0.4f, 0.2f, 0.3f);
        pose.scale(-1, 2, 3);
        TransformLimitation limits = new TransformLimitation();
        limits.getOffsetX().range(-2, 2);
        limits.getRotationY().lock(-0.5f);
        limits.getScaleZ().lock(0);
        Transform base = new Transform().translate(4, 5, 6).rotate(1, 2, 3, false);
        Transform expected = base.copy().translate(2, 0, 0).rotate(0.4f, -0.5f, 0.3f, false).scale(-1, 2, 0);
        assertSame(base, pose.process(base, limits));
        assertTrue(expected.transform().equals(base.transform(), 1e-6f));
        assertTrue(expected.normal().equals(base.normal(), 1e-6f));
    }
}

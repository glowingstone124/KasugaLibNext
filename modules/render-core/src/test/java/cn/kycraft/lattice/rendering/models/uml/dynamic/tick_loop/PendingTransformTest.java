package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}

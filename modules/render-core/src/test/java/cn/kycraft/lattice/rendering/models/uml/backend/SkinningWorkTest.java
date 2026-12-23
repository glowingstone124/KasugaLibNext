package cn.kycraft.lattice.rendering.models.uml.backend;

import org.junit.jupiter.api.Test;

import java.nio.FloatBuffer;

import static org.junit.jupiter.api.Assertions.*;

class SkinningWorkTest {
    @Test void reusesOnlyBitIdenticalPaletteForSameProgramOutputSourceAndCount() {
        SkinningWork work = new SkinningWork();
        FloatBuffer a = FloatBuffer.wrap(new float[]{1f, 2f, 0f});
        FloatBuffer b = FloatBuffer.wrap(new float[]{1f, 2f, 4f});
        work.sourceUploaded(4);
        work.dispatched(4, 7, 20);
        work.publishSnapshot(4, 90, 91, 20, a);

        assertTrue(work.canReuseSnapshot(4, 90, 91, 20, a));
        assertFalse(work.canReuseSnapshot(4, 90, 91, 20, b));
        assertFalse(work.canReuseSnapshot(5, 90, 91, 20, a)); // dirty source
        assertFalse(work.canReuseSnapshot(4, 89, 91, 20, a)); // rebuilt program
        assertFalse(work.canReuseSnapshot(4, 90, 92, 20, a)); // reallocated output
        assertFalse(work.canReuseSnapshot(4, 90, 91, 21, a)); // different count
        assertTrue(work.canReuseSnapshot(4, 90, 91, 20, a));

        // Signed zero differs at the raw-bit level.
        FloatBuffer positive = FloatBuffer.wrap(new float[]{0f, 1f});
        FloatBuffer negative = FloatBuffer.wrap(new float[]{-0f, 1f});
        work.sourceUploaded(6);
        work.dispatched(6, 1, 2);
        work.publishSnapshot(6, 90, 91, 2, positive);
        assertFalse(work.canReuseSnapshot(6, 90, 91, 2, negative));
        assertTrue(work.canReuseSnapshot(6, 90, 91, 2, positive));

        // Failed dispatch or source replacement drops the old result.
        work.invalidateResult();
        assertFalse(work.canReuseSnapshot(6, 90, 91, 2, positive));
        assertTrue(work.needsDispatch(6, 1, 2));
        work.dispatched(6, 1, 2);
        work.publishSnapshot(6, 90, 91, 2, positive);
        work.sourceUploaded(7);
        assertFalse(work.canReuseSnapshot(7, 90, 91, 2, positive));
        assertFalse(work.canReuseSnapshot(6, 90, 91, 2, positive));
        work.invalidate();
        assertTrue(work.needsSource(7));
        assertFalse(work.canReuseSnapshot(7, 90, 91, 2, positive));
    }
}

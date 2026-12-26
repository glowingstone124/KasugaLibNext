package cn.kycraft.lattice.rendering.models.uml.backend;
import org.junit.jupiter.api.Test;
import java.nio.FloatBuffer;
import static org.junit.jupiter.api.Assertions.*;
class SkinningWorkTest {
    private static FloatBuffer palette(float... values) {
        return FloatBuffer.wrap(values);
    }
    private static void publish(SkinningWork work, long source, long skeleton, int vertices,
                                long program, long output, FloatBuffer palette) {
        work.dispatched(source, skeleton, vertices);
        work.publishSnapshot(source, program, output, vertices, palette);
    }

    @Test void staticPoseReusesResultButMorphOrSkeletonChangeInvalidatesIt() {
        SkinningWork work = new SkinningWork();
        assertTrue(work.needsSource(0)); assertTrue(work.needsDispatch(0,7,3));
        work.sourceUploaded(0); work.dispatched(0,7,3);
        assertFalse(work.needsSource(0)); assertFalse(work.needsDispatch(0,7,3));
        assertTrue(work.needsSource(1)); assertTrue(work.needsDispatch(1,7,3));
        // Upload success alone cannot publish an incomplete/failed transform-feedback result.
        work.sourceUploaded(1); assertTrue(work.needsDispatch(1,7,3)); work.dispatched(1,7,3);
        assertTrue(work.needsDispatch(1,8,3)); assertFalse(work.needsSource(1));
        assertTrue(work.needsDispatch(1,7,6));
        work.invalidate(); assertTrue(work.needsSource(1)); assertTrue(work.needsDispatch(1,7,3));
    }

    @Test void identicalPaletteReusesAcrossSkeletonVersionsAndUpdatesLogicalVersion() {
        SkinningWork work = new SkinningWork();
        FloatBuffer palette = palette(1f, 2f, 3f);
        work.sourceUploaded(3);
        publish(work, 3, 7, 252, 11, 22, palette);
        assertTrue(work.needsDispatch(3, 8, 252));
        assertTrue(work.canReuseSnapshot(3, 11, 22, 252, palette));
        work.dispatched(3, 8, 252);
        assertFalse(work.needsDispatch(3, 8, 252));
        // Another pass/pose bump with the same bits can reuse the same output again.
        assertTrue(work.needsDispatch(3, 9, 252));
        assertTrue(work.canReuseSnapshot(3, 11, 22, 252, palette));
        assertTrue(work.needsDispatch(3, 9, 252));
    }

    @Test void rawBitDifferencesIncludingSignedZeroPreventReuse() {
        SkinningWork work = new SkinningWork();
        FloatBuffer same = palette(0f, 1f, Float.NaN);
        work.sourceUploaded(0);
        publish(work, 0, 1, 4, 2, 3, same);
        FloatBuffer negativeZero = palette(-0f, 1f, Float.NaN);
        assertTrue(work.needsDispatch(0, 2, 4));
        assertFalse(work.canReuseSnapshot(0, 2, 3, 4, negativeZero));
        FloatBuffer otherNan = palette(0f, 1f, Float.intBitsToFloat(0x7fc00001));
        assertFalse(work.canReuseSnapshot(0, 2, 3, 4, otherNan));
        assertTrue(work.canReuseSnapshot(0, 2, 3, 4, same));
    }

    @Test void aToBToABitCycleOnlyReusesTheExactLastOutput() {
        SkinningWork work = new SkinningWork();
        FloatBuffer a = palette(1f, 2f, 3f);
        FloatBuffer b = palette(1f, 2f, 4f);
        work.sourceUploaded(0);
        publish(work, 0, 1, 8, 5, 6, a);
        assertTrue(work.canReuseSnapshot(0, 5, 6, 8, a));
        assertTrue(work.needsDispatch(0, 2, 8));
        assertFalse(work.canReuseSnapshot(0, 5, 6, 8, b));
        publish(work, 0, 2, 8, 5, 6, b);
        assertTrue(work.canReuseSnapshot(0, 5, 6, 8, b));
        assertTrue(work.needsDispatch(0, 3, 8));
        assertFalse(work.canReuseSnapshot(0, 5, 6, 8, a));
        publish(work, 0, 3, 8, 5, 6, a);
        assertTrue(work.canReuseSnapshot(0, 5, 6, 8, a));
    }

    @Test void dirtySourceAndRebuiltOutputInvalidateTheSnapshot() {
        SkinningWork work = new SkinningWork();
        FloatBuffer palette = palette(1f, 2f);
        work.sourceUploaded(1);
        publish(work, 1, 1, 10, 20, 30, palette);
        assertTrue(work.needsSource(2));
        assertFalse(work.canReuseSnapshot(2, 20, 30, 10, palette));
        work.sourceUploaded(2);
        assertFalse(work.canReuseSnapshot(2, 20, 30, 10, palette));
        publish(work, 2, 1, 10, 20, 30, palette);
        assertTrue(work.canReuseSnapshot(2, 20, 30, 10, palette));
        // Program or output identity/generation mismatch must not reuse.
        assertFalse(work.canReuseSnapshot(2, 21, 30, 10, palette));
        assertFalse(work.canReuseSnapshot(2, 20, 31, 10, palette));
        assertFalse(work.canReuseSnapshot(2, 20, 30, 11, palette));
        assertTrue(work.canReuseSnapshot(2, 20, 30, 10, palette));
        // A failed/aborted dispatch invalidates the old result before retrying.
        work.invalidateResult();
        assertTrue(work.needsDispatch(2, 1, 10));
        assertFalse(work.canReuseSnapshot(2, 20, 30, 10, palette));
        publish(work, 2, 1, 10, 20, 30, palette);
        assertTrue(work.canReuseSnapshot(2, 20, 30, 10, palette));
        // Empty palette cannot be compared/reused.
        assertFalse(work.canReuseSnapshot(2, 20, 30, 10, palette()));
    }

    @Test void twoStaggeredPassesKeepIndependentSnapshots() {
        SkinningWork shadow = new SkinningWork();
        SkinningWork main = new SkinningWork();
        FloatBuffer palette = palette(1f, 2f, 3f, 4f);
        shadow.sourceUploaded(0); main.sourceUploaded(0);
        publish(shadow, 0, 7, 12, 100, 1, palette);
        publish(main, 0, 8, 12, 101, 2, palette);
        assertTrue(shadow.needsDispatch(0, 9, 12));
        assertTrue(shadow.canReuseSnapshot(0, 100, 1, 12, palette));
        shadow.dispatched(0, 9, 12);
        assertTrue(main.needsDispatch(0, 10, 12));
        assertTrue(main.canReuseSnapshot(0, 101, 2, 12, palette));
        main.dispatched(0, 10, 12);
        // A real change must miss on both passes.
        FloatBuffer changed = palette(1f, 2f, 3f, 5f);
        assertFalse(shadow.canReuseSnapshot(0, 100, 1, 12, changed));
        assertFalse(main.canReuseSnapshot(0, 101, 2, 12, changed));
    }

    @Test void largeDynamicPaletteStopsComparingAfterRepeatedMissesAndRebuildsLater() {
        SkinningWork work = new SkinningWork();
        int length = SkinningWork.LARGE_PALETTE_FLOATS;
        float[] values = new float[length];
        values[length - 1] = 1f;
        FloatBuffer palette = FloatBuffer.wrap(values);
        work.sourceUploaded(0);
        publish(work, 0, 1, 2, 3, 4, palette);
        assertTrue(work.canReuseSnapshot(0, 3, 4, 2, palette));

        // Real dynamic changes: one float differs on every dispatch. After the
        // miss streak, publish is suppressed and comparisons are paused.
        for (int i = 0; i < SkinningWork.MAX_REUSE_MISSES; i++) {
            values[length - 1] = 2f + i;
            assertFalse(work.canReuseSnapshot(0, 3, 4, 2, palette));
            work.dispatched(0, 2 + i, 2);
            work.publishSnapshot(0, 3, 4, 2, palette);
        }
        // Cooldown: comparisons are skipped and publishing is suppressed.
        values[length - 1] = 1f;
        for (int i = 0; i < SkinningWork.REUSE_COOLDOWN_DISPATCHES; i++) {
            assertFalse(work.canReuseSnapshot(0, 3, 4, 2, palette));
            work.dispatched(0, 100 + i, 2);
            work.publishSnapshot(0, 3, 4, 2, palette);
        }
        // The first full dispatch at the end of the cooldown rebuilds the
        // snapshot, so a later skeleton-only change can reuse it again.
        values[length - 1] = 3f;
        work.dispatched(0, 500, 2);
        work.publishSnapshot(0, 3, 4, 2, palette);
        assertTrue(work.canReuseSnapshot(0, 3, 4, 2, palette));
    }
}

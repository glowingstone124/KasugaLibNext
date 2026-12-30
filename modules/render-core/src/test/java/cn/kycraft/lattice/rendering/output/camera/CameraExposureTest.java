package cn.kycraft.lattice.rendering.output.camera;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CameraExposureTest {
    private static final CameraExposure.Settings SETTINGS = new CameraExposure.Settings(1, -8, 4, .125, .5);

    @Test
    void tracksStopsAndBothResponseTimes() {
        CameraExposure camera = new CameraExposure(SETTINGS);
        assertEquals(1, camera.update(1, 0));
        assertEquals(.25, camera.update(16, 125_000_000), 1e-12);
        assertEquals(-2, camera.ev(), 1e-12);
        assertEquals(.5, camera.update(1, 625_000_000), 1e-12);
        assertEquals(.5, camera.update(0, 625_000_000), 1e-12);
        assertEquals(.5, camera.update(0, 500_000_000), 1e-12);
        assertEquals(-.5, Math.log(camera.update(1, 1_125_000_000)) / Math.log(2), 1e-12);
    }

    @Test
    void constantExposureIsIndependentOfFrameCadence() {
        for (int hz : new int[]{1, 24, 30, 60, 144, 240}) {
            CameraExposure camera = new CameraExposure(SETTINGS);
            camera.update(1, 0);
            for (int frame = 1; frame <= hz; frame++) camera.update(256, frame * 1_000_000_000L / hz);
            assertEquals(-8 + 8.0 / 256, camera.ev(), 1e-11);
        }
    }

    @Test
    void cutsAndSeparateViewsKeepIndependentState() {
        CameraExposure left = new CameraExposure(SETTINGS);
        CameraExposure right = new CameraExposure(SETTINGS);
        assertEquals(16, left.update(0, 15));
        assertEquals(1.0 / 256, right.update(Double.MAX_VALUE, 15));
        assertEquals(4, left.ev());
        left.reset();
        assertEquals(0, left.ev());
        assertEquals(.5, left.update(2, 0));
        assertEquals(-8, right.ev());
    }

    @Test
    void blackAndWideDynamicRangeRemainFinite() {
        CameraExposure.Settings immediate = new CameraExposure.Settings(.18, -6, 2, 0, 0);
        CameraExposure camera = new CameraExposure(immediate);
        assertEquals(1, camera.update(.18, 0));
        assertEquals(4, camera.update(0, 1));
        assertEquals(1.0 / 64, camera.update(Double.MAX_VALUE, 2));
        assertEquals(4, camera.update(Double.MIN_VALUE, 3));
        assertEquals(1, camera.update(.18, 4));
        assertEquals(0, immediate.response(0, true));
    }

    @Test
    void invalidInputsNeverPoisonHistory() {
        CameraExposure camera = new CameraExposure(SETTINGS);
        for (double bad : new double[]{Double.NaN, -1, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> camera.update(bad, 0));
            assertThrows(IllegalArgumentException.class, () -> new CameraExposure.Settings(bad, 0, 1, 1, 1));
            assertThrows(IllegalArgumentException.class, () -> new CameraExposure.Settings(1, 0, 1, 1, bad));
        }
        assertThrows(IllegalArgumentException.class, () -> new CameraExposure.Settings(1, 1, 0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new CameraExposure.Settings(1, -33, 0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new CameraExposure.Settings(1, 0, Double.NaN, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new CameraExposure.Settings(0, 0, 1, 1, 1));
        assertEquals(.25, camera.update(4, 0));
    }
}

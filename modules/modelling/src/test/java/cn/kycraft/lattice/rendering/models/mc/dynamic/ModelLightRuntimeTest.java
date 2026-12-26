package cn.kycraft.lattice.rendering.models.mc.dynamic;

import org.junit.jupiter.api.Test;

import static cn.kycraft.lattice.rendering.models.mc.dynamic.ModelLightRuntime.daylightScale;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelLightRuntimeTest {
    @Test void nightAndCoveredLightsKeepTheirAuthoredStrength() {
        assertEquals(1f, daylightScale(.002f, .2f, 15));
        assertEquals(1f, daylightScale(.002f, 1f, 0));
        assertEquals(1f, daylightScale(1f, 1f, 15));
        assertEquals(.002f, daylightScale(.002f, 1f, 15));
        assertEquals(0f, daylightScale(0f, 1f, 15));
    }

    @Test void rainAndPartialCoverGraduallyRestoreIntensity() {
        float noon = daylightScale(.002f, 1f, 15);
        float rain = daylightScale(.002f, .75f, 15);
        float dusk = daylightScale(.002f, .4f, 15);
        assertTrue(noon < rain && rain < .01f);
        assertTrue(rain < dusk && dusk < 1f);
        float previous = 1f;
        for (int sky = 1; sky <= 15; sky++) {
            float scale = daylightScale(.002f, 1f, sky);
            assertTrue(scale < previous && scale >= noon);
            previous = scale;
        }
    }
}

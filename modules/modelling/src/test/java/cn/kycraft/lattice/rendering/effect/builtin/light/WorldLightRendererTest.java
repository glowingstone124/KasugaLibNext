package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.rendering.lighting.LightBuffer;
import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static cn.kycraft.lattice.rendering.effect.builtin.light.WorldLightRenderer.hasScattering;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldLightRendererTest {
    private static final LightFrame RAIN = LightFrame.world(LightSource.spot(0, 0, 0)
            .medium(0f, 0f).rainDensity(.2f).build());
    private static final LightFrame DRY = LightFrame.world(LightSource.volumetric(0, 0, 0)
            .medium(.1f, 0f).rainDensity(0f).build());

    @Test void weatherEndpointsAndTransitions() {
        assertFalse(hasScattering(List.of(RAIN), 1, 0f));
        assertTrue(hasScattering(List.of(RAIN), 1, .001f));
        assertTrue(hasScattering(List.of(RAIN), 1, 1f));
        assertTrue(hasScattering(List.of(DRY), 1, 0f));
        assertTrue(hasScattering(List.of(DRY), 1, .999f));
        assertFalse(hasScattering(List.of(DRY), 1, 1f));
        assertTrue(hasScattering(List.of(RAIN, DRY), 2, .5f));
    }

    @Test void firstPackedVolumeDeterminesWhetherToSplit() {
        List<LightFrame> lights = List.of(RAIN, DRY);
        LightBuffer.Layout layout = new LightBuffer.Layout();
        layout.prepare(lights, LightBuffer.RECORD_TEXELS);
        assertFalse(hasScattering(lights, layout.count(), 0f));
        layout.prepare(lights, 2 * LightBuffer.RECORD_TEXELS);
        assertTrue(hasScattering(lights, layout.count(), 0f));
    }

    @Test void constantMediumAndNonScatteringLights() {
        LightFrame point = LightFrame.world(LightSource.point(0, 0, 0).build());
        LightFrame area = LightFrame.world(LightSource.area(0, 0, 0, 1, 1).build());
        LightFrame off = LightFrame.world(RAIN.source().toBuilder().intensity(0f).build());
        assertFalse(hasScattering(List.of(point, area, off), 3, 1f));
        LightFrame fog = LightFrame.world(LightSource.volumetric(0, 0, 0).medium(.1f, 0f).build());
        assertTrue(hasScattering(List.of(fog), 1, 0f));
        assertTrue(hasScattering(List.of(fog), 1, 1f));
    }

    @Test void exhaustedShadowBudgetPacksExactlyOneEmitterAndOneDirectContribution() {
        LightFrame panel = LightFrame.world(LightSource.area(1, 2, 3, 4, 1)
                .shadows(true).emission(3).build());
        List<LightFrame> lights = new ArrayList<>(List.of(panel));
        AreaShadows.append(lights, List.of(new AreaShadows.Panel(panel, false)), Vec3.ZERO, 2,
                new int[0], new float[0], 0, true);

        assertEquals(2, lights.size());
        ByteBuffer data = ByteBuffer.allocate(2 * LightBuffer.BYTES_PER_LIGHT);
        for (LightFrame light : lights) LightBuffer.write(data, light, 0, 0, 0);
        // The shader reads emission and surface lighting from the last texel's x and y.
        int extra = LightBuffer.BYTES_PER_LIGHT - 4 * Float.BYTES;
        assertEquals(3f, data.getFloat(extra));
        assertEquals(0f, data.getFloat(extra + Float.BYTES));
        assertEquals(0f, data.getFloat(extra + LightBuffer.BYTES_PER_LIGHT));
        assertEquals(1f, data.getFloat(extra + LightBuffer.BYTES_PER_LIGHT + Float.BYTES));
    }
}

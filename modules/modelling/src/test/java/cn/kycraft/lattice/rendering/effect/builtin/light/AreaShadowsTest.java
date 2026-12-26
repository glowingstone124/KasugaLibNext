package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AreaShadowsTest {
    @Test
    void keepsSurfaceLightWhenNoShadowMapIsAvailable() {
        LightFrame panel = LightFrame.world(LightSource.area(0, 0, 0, 4, 1).shadows(true).build());
        List<LightFrame> lights = new ArrayList<>();

        AreaShadows.append(lights, List.of(panel), Vec3.ZERO, 2,
                new int[0], new float[0], 0, false);

        assertEquals(1, lights.size());
        assertEquals(LightSource.Type.AREA, lights.getFirst().source().type());
        assertFalse(lights.getFirst().source().shadows());
        assertTrue(lights.getFirst().source().surfaceLighting());
    }

    @Test
    void keepsUncoveredPanelsLitWhenTheShadowBudgetIsPartiallyUsed() {
        LightFrame near = LightFrame.world(LightSource.area(0, 0, 0, 4, 1).shadows(true).build());
        LightFrame far = LightFrame.world(LightSource.area(6, 0, 0, 4, 1).shadows(true).build());
        List<LightFrame> lights = new ArrayList<>();
        int[] slots = new int[1];

        AreaShadows.append(lights, List.of(near, far), Vec3.ZERO, 2, slots, new float[1], 0, true);

        assertEquals(0, slots[0]);
        assertEquals(2, lights.size());
        assertEquals(LightSource.Type.SPOT, lights.getFirst().source().type());
        assertEquals(LightSource.Type.AREA, lights.getLast().source().type());
        assertFalse(lights.getLast().source().shadows());
        assertTrue(lights.getLast().source().surfaceLighting());
    }

    @Test
    void usesAreaSamplesWhenThePanelHasAShadowSlot() {
        LightFrame panel = LightFrame.world(LightSource.area(0, 0, 0, 4, 1).shadows(true).build());
        List<LightFrame> lights = new ArrayList<>();
        int[] slots = new int[1];

        AreaShadows.append(lights, List.of(panel), Vec3.ZERO, 2, slots, new float[1], 0, true);

        assertEquals(1, lights.size());
        assertEquals(0, slots[0]);
        assertEquals(LightSource.Type.SPOT, lights.getFirst().source().type());
        assertTrue(lights.getFirst().source().intensity() > 0);
    }
}

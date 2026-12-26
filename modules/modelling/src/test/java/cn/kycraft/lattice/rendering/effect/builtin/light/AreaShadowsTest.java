package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AreaShadowsTest {
    @Test
    void keepsEachUncoveredFaceLitWhenNoShadowMapIsAvailable() {
        LightFrame panel = LightFrame.world(LightSource.area(0, 0, 0, 4, 1)
                .intensity(2).emission(3).twoSided(true).shadows(true).build());
        List<LightFrame> lights = new ArrayList<>();

        AreaShadows.append(lights, List.of(new AreaShadows.Panel(panel, false)), Vec3.ZERO, 2,
                new int[0], new float[0], 0, false);

        assertEquals(2, lights.size());
        for (LightFrame light : lights) {
            assertEquals(LightSource.Type.AREA, light.source().type());
            assertFalse(light.source().twoSided());
            assertFalse(light.source().shadows());
            assertTrue(light.source().surfaceLighting());
            assertEquals(0, light.source().emission());
        }
        assertEquals(2, lights.getFirst().source().intensity());
        assertEquals(2, lights.getLast().source().intensity());
        Vector3d frontNormal = lights.getFirst().axisU().cross(lights.getFirst().axisV(), new Vector3d());
        Vector3d backNormal = lights.getLast().axisU().cross(lights.getLast().axisV(), new Vector3d());
        assertTrue(frontNormal.dot(backNormal) < 0);
    }

    @Test
    void allocatesFallbackPerUncoveredFaceWhenOnlyOneSideGetsAShadow() {
        LightFrame panel = new LightFrame(LightSource.area(2, -4, 1, 4, 1).rotation(30, 65)
                .intensity(2).emission(3).twoSided(true).shadows(true).build(),
                new Matrix4d().translation(3, 5, 7).scale(-2, 1, 3).m10(.4));
        List<LightFrame> lights = new ArrayList<>();
        int[] slots = new int[1];

        AreaShadows.append(lights, List.of(new AreaShadows.Panel(panel, false)), Vec3.ZERO, 2, slots, new float[1], 0, true);

        assertEquals(0, slots[0]);
        assertEquals(2, lights.size());
        assertEquals(LightSource.Type.SPOT, lights.getFirst().source().type());
        assertTrue(lights.getFirst().source().shadows());
        assertEquals(LightSource.Type.AREA, lights.getLast().source().type());
        assertFalse(lights.getLast().source().twoSided());
        assertFalse(lights.getLast().source().shadows());
        assertTrue(lights.getLast().source().surfaceLighting());
        assertEquals(0, lights.getLast().source().emission());
        assertEquals(2, lights.getLast().source().intensity());
        LightFrame fallback = lights.getLast();
        assertEquals(panel.position(), fallback.position());
        assertEquals(panel.rangeScale(), fallback.rangeScale());
        assertTrue(fallback.axisU().equals(panel.axisU().negate(), 1e-6));
        assertTrue(fallback.axisV().equals(panel.axisV(), 1e-6));
        Vector3d shadowDirection = lights.getFirst().transform().transformDirection(new Vector3d(0, 0, 1));
        assertTrue(shadowDirection.dot(fallback.axisU().cross(fallback.axisV())) < 0);
    }

    @Test
    void requiredPanelNeverFallsBackToLightThroughWalls() {
        LightFrame panel = LightFrame.world(LightSource.area(0, 0, 0, 4, 1)
                .emission(3).twoSided(true).shadows(true).build());
        List<LightFrame> lights = new ArrayList<>(List.of(panel));
        List<AreaShadows.Panel> panels = List.of(new AreaShadows.Panel(panel, true));
        AreaShadows.append(lights, panels, Vec3.ZERO, 2, new int[1], new float[1], 0, false);
        assertEquals(List.of(panel), lights);
        AreaShadows.append(lights, panels, Vec3.ZERO, 2, new int[1], new float[1], 0, true);
        assertEquals(2, lights.size());
        assertEquals(LightSource.Type.SPOT, lights.getLast().source().type());
    }

    @Test
    void usesAreaSamplesWhenThePanelHasAShadowSlot() {
        LightFrame panel = LightFrame.world(LightSource.area(0, 0, 0, 4, 1).shadows(true).build());
        List<LightFrame> lights = new ArrayList<>();
        int[] slots = new int[1];

        AreaShadows.append(lights, List.of(new AreaShadows.Panel(panel, false)), Vec3.ZERO, 2, slots, new float[1], 0, true);

        assertEquals(1, lights.size());
        assertEquals(0, slots[0]);
        assertEquals(LightSource.Type.SPOT, lights.getFirst().source().type());
        assertTrue(lights.getFirst().source().intensity() > 0);
    }
}

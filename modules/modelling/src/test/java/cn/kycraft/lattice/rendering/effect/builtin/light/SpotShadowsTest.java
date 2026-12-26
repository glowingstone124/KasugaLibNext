package cn.kycraft.lattice.rendering.effect.builtin.light;

import cn.kycraft.lattice.rendering.lighting.LightFrame;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpotShadowsTest {
    private static final LightFrame SPOT = LightFrame.world(LightSource.spot(0, 0, 0).build());
    private static final LightFrame POINT = LightFrame.world(LightSource.point(0, 0, 0).build());

    @Test
    void narrowSpotReachesOverhangingPanelEvenWhenItMissesTheHostCell() {
        Matrix4f view = new Matrix4f().perspective((float) Math.toRadians(4), 1, .01f, 2)
                .lookAt(.5f, .9f, -1, .5f, .9f, 0, 0, 1, 0);
        FrustumIntersection frustum = new FrustumIntersection(view);
        // The beam crosses the lower 3/16 overhang of the panel directly above it.
        assertTrue(frustum.testAab(0, 1 - 3 / 16f, -1 / 16f, 1, 2, 1 / 16f));
        assertFalse(frustum.testAab(0, 1, 0, 1, 2, 1));
        assertTrue(TerrainShadows.intersectsCasterCell(frustum, 0, 1, 0, 1));
        assertTrue(TerrainShadows.intersectsCasterCell(frustum, 0, 1, 0, 16));
        assertFalse(TerrainShadows.intersectsCasterCell(frustum, 0, 2, 0, 1));
    }

    @Test
    void ordinarySpotsKeepPriorityAndRequiredSpotsUseNearestRemainingSlots() {
        LightFrame far = new LightFrame(SPOT.source(), new Matrix4d().translation(20, 0, 0));
        LightFrame near = new LightFrame(SPOT.source(), new Matrix4d().translation(9, 0, 0));
        List<LightFrame> lights = new ArrayList<>(List.of(POINT, SPOT));
        List<LightFrame> required = new ArrayList<>(List.of(far, near));
        int[] slots = {99, 99};

        SpotShadows.assignSlots(lights, required, new Vec3(10, 0, 0), slots, true);

        assertEquals(List.of(POINT, SPOT, near), lights);
        assertEquals(List.of(far, near), required);
        assertArrayEquals(new int[]{1, 2}, slots);
    }

    @Test
    void requiredSpotIsDroppedWhenTheShadowAtlasIsFull() {
        List<LightFrame> lights = new ArrayList<>(List.of(SPOT));
        int[] slots = {99};

        SpotShadows.assignSlots(lights, List.of(SPOT), Vec3.ZERO, slots, true);

        assertEquals(List.of(SPOT), lights);
        assertArrayEquals(new int[]{0}, slots);
    }

    @Test
    void requiredSpotIsDroppedWhenTerrainShadowResourcesAreNotReady() {
        List<LightFrame> lights = new ArrayList<>();
        int[] slots = {99};

        SpotShadows.assignSlots(lights, List.of(SPOT), Vec3.ZERO, slots, false);

        assertEquals(List.of(), lights);
        assertArrayEquals(new int[]{-1}, slots);
    }

    @Test
    void unsupportedRequiredLightsNeverBecomeUnshadowedLights() {
        LightFrame disabledSpot = LightFrame.world(SPOT.source().toBuilder().shadows(false).build());
        LightFrame zeroSpot = LightFrame.world(SPOT.source().toBuilder().intensity(0).build());
        List<LightFrame> lights = new ArrayList<>();
        int[] slots = {99, 99, 99};

        SpotShadows.assignSlots(lights, List.of(POINT, disabledSpot, zeroSpot), Vec3.ZERO, slots, true);

        assertEquals(List.of(), lights);
        assertArrayEquals(new int[]{-1, -1, -1}, slots);
    }

    @Test
    void ordinarySpotOverflowRetainsExistingUnshadowedLightBehavior() {
        LightFrame second = new LightFrame(SPOT.source(), new Matrix4d().translation(2, 0, 0));
        List<LightFrame> lights = new ArrayList<>(List.of(SPOT, second));
        int[] slots = {99};

        SpotShadows.assignSlots(lights, List.of(), Vec3.ZERO, slots, true);

        assertEquals(List.of(SPOT, second), lights);
        assertArrayEquals(new int[]{0}, slots);
    }

    @Test
    void capsAtlasMemoryIncludingPaddingAndAllThreeLayers() {
        assertEquals(64, SpotShadows.memoryCappedBudget(64, 512, 4096, 576));
        assertEquals(56, SpotShadows.memoryCappedBudget(64, 512, 4096, 575));
        assertEquals(25, SpotShadows.memoryCappedBudget(64, 512, 4096, 256));
        assertEquals(16, SpotShadows.memoryCappedBudget(64, 512, 2048, 576));
        assertEquals(7, SpotShadows.memoryCappedBudget(7, 512, 4096, 256));
        assertEquals(0, SpotShadows.memoryCappedBudget(64, 512, 4096, 8));
        assertEquals(20, SpotShadows.memoryCappedBudget(64, 512, 4096, 192));
        assertEquals(6, SpotShadows.memoryCappedBudget(64, 1024, 4096, 256));
    }

    @Test
    void zeroMemoryBudgetDisablesShadowAtlasAllocation() {
        assertEquals(0, SpotShadows.memoryCappedBudget(64, 512, 4096, 0));
        assertEquals(0, SpotShadows.memoryCappedBudget(64, 512, 4096, -1));
    }
}

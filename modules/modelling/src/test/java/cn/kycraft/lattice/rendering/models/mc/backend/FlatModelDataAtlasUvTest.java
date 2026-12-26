package cn.kycraft.lattice.rendering.models.mc.backend;

import org.joml.Vector2f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FlatModelDataAtlasUvTest {
    // Slot 1 is a rotated rectangle in the atlas; slot 0 is deliberately different.
    private static final float[] ATLAS = {
            0f, 0f, .125f, 0f, .125f, .125f, 0f, .125f,
            .75f, .25f, .75f, .5f, .25f, .5f, .25f, .25f
    };

    @Test
    void closedUvCornersMapToTheirOwnAtlasCorners() {
        assertAtlasUv(0f, 0f, .75f, .25f);
        assertAtlasUv(1f, 0f, .75f, .5f);
        assertAtlasUv(1f, 1f, .25f, .5f);
        assertAtlasUv(0f, 1f, .25f, .25f);
    }

    @Test
    void bbmodelFaceDoesNotFoldAtTheRightOrBottomTextureEdge() {
        assertAtlasUv(.5f, .75f, true, .375f, .375f);
        assertAtlasUv(1f, .75f, true, .375f, .5f);
        assertAtlasUv(1f, 1f, true, .25f, .5f);
        assertAtlasUv(.5f, 1f, true, .25f, .375f);
    }

    @Test
    void bbmodelBevelKeepsBothCornersNearTheSameSpriteEdge() {
        assertAtlasUv(-.00505f / 128, 42f / 128, true, .5859375f, .25f);
        assertAtlasUv(3.05505f / 128, 42f / 128, true, .5859375f, .2559669f);
        assertAtlasUv(1.0001f, -.0001f, true, .75f, .5f);
    }

    @Test
    void pmxCoordinatesOutsideTheSpriteStillRepeatPerAxis() {
        assertAtlasUv(1.5f, -.25f, .375f, .375f);
        assertAtlasUv(2f, -1f, .75f, .25f);
        assertAtlasUv(1f, 1.75f, .375f, .5f);
        assertAtlasUv(-.5f, 1f, .25f, .375f);
    }

    private static void assertAtlasUv(float u, float v, float atlasU, float atlasV) {
        assertAtlasUv(u, v, false, atlasU, atlasV);
    }

    private static void assertAtlasUv(float u, float v, boolean clamp, float atlasU, float atlasV) {
        Vector2f result = new Vector2f();
        FlatModelData.mapAtlasUv(u, v, ATLAS, 8, clamp, result);
        assertEquals(atlasU, result.x, 1e-7f);
        assertEquals(atlasV, result.y, 1e-7f);
    }
}

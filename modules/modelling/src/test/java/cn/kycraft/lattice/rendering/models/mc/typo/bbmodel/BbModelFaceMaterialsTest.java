package cn.kycraft.lattice.rendering.models.mc.typo.bbmodel;

import cn.kycraft.lattice.rendering.models.uml.loaders.MaterialSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialAlphaMode;
import org.joml.Vector2f;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;

class BbModelFaceMaterialsTest {
    private final MaterialSetBuilder<Integer> builder = new KsgBbModelLoader("coverage").materialSetBuilder();
    private final BbModelFaceMaterials faces = new BbModelFaceMaterials(new HashMap<>());
    private final Texture sheet = new Texture("sheet", 16, 8, null);

    private MaterialSet mixedSheet() {
        // Left half has painted metal and holes. A single antialiased texel lives to its right.
        BufferedImage image = new BufferedImage(4, 2, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0xff224466);
        image.setRGB(1, 1, 0xff557788);
        image.setRGB(2, 1, 0x90224466);
        faces.add(0, sheet, image, builder);
        faces.add(1, new Texture("next", 4, 2, null), null, builder);
        return faces.finish(builder);
    }

    @Test void cutoutAndBlendShareOneSpriteAndKeepAuthoredIndices() {
        MaterialSet set = mixedSheet();
        Material metal = region(8, 8, 0, 0);
        Material glass = region(8, 4, 16, 8);
        assertEquals(MaterialAlphaMode.MASK, metal.getData().alphaMode());
        assertEquals(MaterialAlphaMode.BLEND, glass.getData().alphaMode());
        assertSame(sheet, metal.getTextures()[0]);
        assertSame(sheet, glass.getTextures()[0]);
        assertSame(glass, set.getMaterials()[0]);
        assertEquals("next", set.getMaterials()[1].getTextures()[0].getId());
        assertSame(metal, region(0, 0, 16, 4));
        assertSame(glass, region(0, 0, 8.01f, 8));
        assertSame(glass, region(-1, 0, 3, 8));
        assertSame(glass, region(0, 0, 0, 8));
        assertSame(glass, region(16, 0, 20, 8));
    }

    @Test void uniformSheetsKeepTheirSingleMaterialAndFallback() {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0x80665544);
        faces.add(0, sheet, image, builder);
        faces.add(BbModelFaceMaterials.MISSING_TEXTURE, new Texture("missing", 1, 1, null), null, builder);
        MaterialSet set = faces.finish(builder);
        assertEquals(2, set.getMaterials().length);
        assertEquals(MaterialAlphaMode.BLEND, region(0, 0, 16, 8).getData().alphaMode());
        assertSame(set.getMaterials()[1], faces.resolve(23, new Vector2f[0]));
    }

    @Test void cubeAndMeshUseTheirOwnPixelBoundsOnTheSameSheet() {
        BbModelDefinition model = BbModelDefinition.parse("""
                {"resolution":{"width":16,"height":8},"textures":[{"id":"sheet"}],"elements":[
                  {"uuid":"bar","type":"cube","from":[0,0,0],"to":[16,8,1],"faces":{
                    "north":{"uv":[8,8,0,0],"rotation":90,"texture":0}}},
                  {"uuid":"detail","type":"mesh","vertices":{"a":[0,0,0],"b":[0,8,0],"c":[8,8,0]},
                   "faces":{"solid":{"vertices":["a","b","c"],"uv":{"a":[0,0],"b":[0,4],"c":[16,4]},"texture":0},
                            "soft":{"vertices":["a","b","c"],"uv":{"a":[8,4],"b":[8,8],"c":[16,8]},"texture":0}}}
                ]}
                """);
        MaterialSet set = mixedSheet();
        Model baked = KsgBbModelLoader.buildSkeletonAndGeometry(model, faces, set);
        int cutouts = 0;
        int blends = 0;
        for (Mesh mesh : baked.getMeshes()) {
            Material material = mesh.getMaterials()[0];
            assertSame(sheet, material.getTextures()[0]);
            if (material.getData().alphaMode() == MaterialAlphaMode.MASK) cutouts++;
            if (material.getData().alphaMode() == MaterialAlphaMode.BLEND) blends++;
        }
        assertEquals(2, cutouts);
        assertEquals(1, blends);
    }

    @Test void emissiveTexturesMarkTheirSprites() {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, 0x80445566);
        faces.add(0, sheet, image, builder, true);
        MaterialSet set = faces.finish(builder);
        assertTrue(set.getMaterials()[0].getSprites().getFirst().getSprite(0).emissive);
    }

    private Material region(float x0, float y0, float x1, float y1) {
        return faces.resolve(0, new Vector2f[]{new Vector2f(x0, y0), new Vector2f(x1, y1)});
    }
}

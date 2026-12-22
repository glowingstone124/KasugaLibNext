package cn.kycraft.lattice.rendering.models.mc.typo.bbmodel;

import cn.kycraft.lattice.rendering.models.uml.loaders.MaterialSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.MaterialAlphaMode;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;

import java.awt.image.BufferedImage;
import java.util.BitSet;
import java.util.LinkedHashMap;
import java.util.Map;

/** Load-time coverage for BBModel sheets that pack solid parts and translucent details together. */
final class BbModelFaceMaterials {
    static final int MISSING_TEXTURE = -1;
    private final Map<Integer, Material> materials;
    private final Map<Integer, MixedSheet> mixed = new LinkedHashMap<>();

    BbModelFaceMaterials(Map<Integer, Material> materials) {
        this.materials = materials;
    }

    void add(int index, Texture texture, @Nullable BufferedImage image, MaterialSetBuilder<Integer> builder) {
        add(index, texture, image, builder, false);
    }

    void add(int index, Texture texture, @Nullable BufferedImage image, MaterialSetBuilder<Integer> builder,
             boolean emissive) {
        BbModelMaterialData data = BbModelMaterialData.from(image);
        builder.registerTexture(index, texture)
                .useTexture(index).setMaterialData(data)
                .addSpriteBuildingFunc((owner, sprites, material) ->
                        sprites.textureId(index).emissive(emissive).endSprite())
                .endMaterial(index);
        materials.put(index, builder.getNamedMaterial(index));
        if (image != null && data.alphaMode() == MaterialAlphaMode.BLEND) {
            MixedSheet sheet = new MixedSheet(image, texture, emissive);
            if (sheet.hasBinaryTexels) mixed.put(index, sheet);
        }
    }

    MaterialSet finish(MaterialSetBuilder<Integer> builder) {
        // Append variants after the authored slots so callers can still address the original
        // materials by index. Both passes reference the same texture and atlas sprite.
        for (Map.Entry<Integer, MixedSheet> entry : mixed.entrySet()) {
            int index = entry.getKey();
            builder.useTexture(index)
                    .setMaterialData(new BbModelMaterialData(MaterialAlphaMode.MASK, BbModelMaterialData.DEFAULT_ALPHA_CUTOFF))
                    .addSpriteBuildingFunc((owner, sprites, material) ->
                            sprites.textureId(index).emissive(entry.getValue().emissive).endSprite())
                    .endMaterial();
            entry.getValue().cutout = builder.getMaterials().getLast();
        }
        return builder.endMaterialSet();
    }

    @Nullable Material resolve(int index, Vector2f[] uvs) {
        MixedSheet sheet = mixed.get(index);
        if (sheet != null && sheet.binaryCoverage(uvs)) return sheet.cutout;
        return materials.getOrDefault(index, materials.get(MISSING_TEXTURE));
    }

    private static final class MixedSheet {
        private Material cutout;
        private final boolean emissive;
        private final BitSet[] partialRows;
        private boolean hasBinaryTexels;
        private final int width;
        private final int height;
        private final double scaleU;
        private final double scaleV;

        MixedSheet(BufferedImage image, Texture texture, boolean emissive) {
            this.emissive = emissive;
            width = image.getWidth();
            height = image.getHeight();
            partialRows = new BitSet[height];
            scaleU = width / (double) texture.getWidth();
            scaleV = height / (double) texture.getHeight();
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int alpha = image.getRGB(x, y) >>> 24;
                    if (alpha == 0 || alpha == 255) {
                        hasBinaryTexels = true;
                        continue;
                    }
                    if (partialRows[y] == null) partialRows[y] = new BitSet();
                    partialRows[y].set(x);
                }
            }
        }

        boolean binaryCoverage(Vector2f[] uvs) {
            double minU = width, maxU = 0, minV = height, maxV = 0;
            for (Vector2f uv : uvs) {
                double u = uv.x * scaleU;
                double v = uv.y * scaleV;
                // Wrapped or invalid coordinates keep the original blend pass.
                if (!Double.isFinite(u) || !Double.isFinite(v) || u < 0 || u > width || v < 0 || v > height) return false;
                minU = Math.min(minU, u);
                maxU = Math.max(maxU, u);
                minV = Math.min(minV, v);
                maxV = Math.max(maxV, v);
            }
            if (minU == maxU || minV == maxV) return false;
            // UVs denote texel edges. An adjacent glass pane at the exclusive end is unrelated.
            for (int y = (int) minV; y < maxV; y++) {
                BitSet row = partialRows[y];
                if (row == null) continue;
                int hit = row.nextSetBit((int) minU);
                if (hit >= 0 && hit < maxU) return false;
            }
            return true;
        }
    }
}

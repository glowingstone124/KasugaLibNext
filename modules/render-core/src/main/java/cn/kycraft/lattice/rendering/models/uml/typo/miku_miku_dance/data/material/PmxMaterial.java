package cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.material;

import org.joml.Vector3f;
import org.joml.Vector4f;

/**
 * One PMX material and its consecutive run of surface indices. Names identify the
 * material; base, sphere and toon textures are selected by their separate indices.
 * The constructor retains the supplied color vectors and drawing flags.
 */
public class PmxMaterial {

    /**
     * Material text fields: {@code localTextureName} is its local-language name,
     * {@code engTextureName} its English name, and {@code metaData} its free-form memo.
     */
    public final String localTextureName, engTextureName, metaData;
    /**
     * RGBA material colors: {@code diffuseColor} supplies the diffuse color and opacity;
     * {@code edgeColor} supplies the outline color and opacity. Both vectors are shared
     * with the code that supplied them.
     */
    public final Vector4f diffuseColor, edgeColor;
    /**
     * RGB coefficients: {@code specularColor} is the specular highlight color and
     * {@code ambientColor} the ambient color. Both vectors are retained by reference.
     */
    public final Vector3f specularColor, ambientColor;
    /**
     * The stored PMX specular exponent ({@code shininess}) and outline size
     * ({@code edgePercentage}); the outline value is retained at its file scale.
     */
    public final float shininess, edgePercentage;
    /**
     * Drawing flags for this material, including culling, shadows and outlining.
     */
    public final PmxMaterialFlags flags;
    /**
     * Texture selections: {@code textureIndex} and {@code sphereTextureIndex} address the
     * model's texture table, with {@code -1} for no entry. {@code toonTextureIndex} uses
     * that table for external toon textures, or a built-in slot when
     * {@link #usingInternalTexture} is true.
     */
    public final Number textureIndex, sphereTextureIndex, toonTextureIndex;
    /**
     * Raw sphere-map blend mode from the material entry.
     */
    public final byte blendingMode;
    /**
     * True when the toon texture uses a built-in slot; false when the toon index refers
     * to the model's texture table.
     */
    public final boolean usingInternalTexture;
    /**
     * Number of consecutive surface indices assigned to this material. Three indices
     * describe one triangle; each material's run follows the previous material's run.
     */
    public final int meshCount;

    /**
     * Stores one material without copying its vector, numeric index or flags objects.
     * The internal toon flag is interpreted as false for zero and true for any nonzero byte.
     *
     * @param localTextureName local-language material name
     * @param engTextureName English-language material name
     * @param diffuseColor diffuse RGBA, including opacity
     * @param specularColor specular RGB
     * @param shininess PMX specular exponent
     * @param ambientColor ambient RGB
     * @param flags drawing flags for this surface run
     * @param edgeColor outline RGBA
     * @param edgePercentage stored outline size
     * @param textureIndex base texture-table index, or {@code -1}
     * @param sphereTextureIndex sphere texture-table index, or {@code -1}
     * @param blendingMode raw sphere-map blend mode
     * @param internalTextureFlag zero for an external toon texture; nonzero for a built-in toon slot
     * @param toonTextureIndex index into the selected toon source
     * @param metaData free-form material memo
     * @param meshCount number of surface indices covered, in groups of three
     */
    public PmxMaterial(String localTextureName, String engTextureName,
                       Vector4f diffuseColor, Vector3f specularColor,
                       float shininess, Vector3f ambientColor,
                       PmxMaterialFlags flags,
                       Vector4f edgeColor,
                       float edgePercentage,
                       Number textureIndex,
                       Number sphereTextureIndex,
                       byte blendingMode,
                       byte internalTextureFlag,
                       Number toonTextureIndex,
                       String metaData,
                       int meshCount) {
        this.localTextureName = localTextureName;
        this.engTextureName = engTextureName;
        this.diffuseColor = diffuseColor;
        this.specularColor = specularColor;
        this.shininess = shininess;
        this.ambientColor = ambientColor;
        this.flags = flags;
        this.edgeColor = edgeColor;
        this.edgePercentage = edgePercentage;
        this.textureIndex = textureIndex;
        this.sphereTextureIndex = sphereTextureIndex;
        this.blendingMode = blendingMode;
        this.usingInternalTexture = internalTextureFlag != 0;
        this.toonTextureIndex = toonTextureIndex;
        this.metaData = metaData;
        this.meshCount = meshCount;
    }
}

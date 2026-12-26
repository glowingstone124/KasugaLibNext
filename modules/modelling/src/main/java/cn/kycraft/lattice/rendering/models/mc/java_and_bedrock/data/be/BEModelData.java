package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.be;

import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelData;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponents;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponentsHolder;
import lombok.Getter;
import org.joml.Vector3f;

/** Model metadata produced by the Bedrock geometry loader. */
@Getter
public class BEModelData implements ModelData, ModelComponentsHolder {

    private final String identifier;
    private final String formatVersion;
    private final float textureWidth;
    private final float textureHeight;
    private final float visibleBoundsWidth;
    private final float visibleBoundsHeight;
    private final Vector3f visibleBoundsOffset;
    private final boolean legacy;
    private final ModelComponents components;

    /**
     * Creates Bedrock model metadata without authored Lattice components.
     *
     * @param identifier model identifier from the source geometry
     * @param formatVersion source format version
     * @param textureWidth texture width in pixels
     * @param textureHeight texture height in pixels
     * @param visibleBoundsWidth visible bounds width
     * @param visibleBoundsHeight visible bounds height
     * @param visibleBoundsOffset visible bounds offset
     * @param legacy whether the legacy Bedrock geometry format was used
     */
    public BEModelData(String identifier, String formatVersion, float textureWidth, float textureHeight,
                       float visibleBoundsWidth, float visibleBoundsHeight, Vector3f visibleBoundsOffset, boolean legacy) {
        this(identifier, formatVersion, textureWidth, textureHeight, visibleBoundsWidth, visibleBoundsHeight,
                visibleBoundsOffset, legacy, null);
    }

    /**
     * Creates Bedrock model metadata.
     *
     * @param identifier model identifier from the source geometry
     * @param formatVersion source format version
     * @param textureWidth texture width in pixels
     * @param textureHeight texture height in pixels
     * @param visibleBoundsWidth visible bounds width
     * @param visibleBoundsHeight visible bounds height
     * @param visibleBoundsOffset visible bounds offset
     * @param legacy whether the legacy Bedrock geometry format was used
     * @param components parsed Lattice model components, or {@code null}
     */
    public BEModelData(String identifier, String formatVersion,
                       float textureWidth, float textureHeight,
                       float visibleBoundsWidth, float visibleBoundsHeight,
                       Vector3f visibleBoundsOffset,
                       boolean legacy, ModelComponents components) {
        this.identifier = identifier;
        this.textureWidth = textureWidth;
        this.textureHeight = textureHeight;
        this.visibleBoundsWidth = visibleBoundsWidth;
        this.visibleBoundsHeight = visibleBoundsHeight;
        this.visibleBoundsOffset = visibleBoundsOffset;
        this.formatVersion = formatVersion;
        this.legacy = legacy;
        this.components = components;
    }

    @Override
    public boolean isMeshTriangles() {
        return false;
    }

    @Override
    /**
     * Returns the parsed Lattice model components.
     *
     * @return model components, or {@code null} when none were authored
     */
    public ModelComponents components() { return components; }
}

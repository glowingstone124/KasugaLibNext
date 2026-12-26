package cn.kycraft.lattice.rendering.cloud;

import java.util.Objects;

/**
 * An immutable layer profile for the continuous sky. Its vertical extent and noise scale use world units. Layer density is independent of the field's global coverage.
 * @param type layer profile
 * @param baseHeight absolute base altitude in blocks
 * @param thickness vertical extent in blocks
 * @param detailScale detail scale in world units
 * @param coverageBias signed offset to the layer's coverage
 * @param density layer density multiplier from zero to four
 */
public record SkyCloudLayer(Type type, float baseHeight, float thickness, float detailScale, float coverageBias, float density) {
    /**
     * Chooses the profile's initial density: 2 for cumulus, 1.5 for stratiform and 0.55 for cirrus.
     * @param type layer profile
     * @param baseHeight absolute base altitude in blocks
     * @param thickness vertical extent in blocks
     * @param detailScale detail scale in world units
     * @param coverageBias signed offset to the layer's coverage
     * @throws IllegalArgumentException if a numeric setting is non-finite or outside the supported ranges
     */
    public SkyCloudLayer(Type type, float baseHeight, float thickness, float detailScale, float coverageBias) {
        this(type, baseHeight, thickness, detailScale, coverageBias, type == Type.CIRRUS ? .55f : type == Type.CUMULUS ? 2 : 1.5f);
    }
    /**
     * Validates the profile. Thickness is 32–20000 blocks, detail scale 128–40000, absolute base altitude at most 100000, absolute coverage bias at most one, and density zero to four.
     * @param type layer profile
     * @param baseHeight absolute base altitude in blocks
     * @param thickness vertical extent in blocks
     * @param detailScale detail scale in world units
     * @param coverageBias signed offset to the layer's coverage
     * @param density layer density multiplier
     * @throws IllegalArgumentException if a numeric value is non-finite or outside its range
     * @throws NullPointerException if the layer type is null
     */
    public SkyCloudLayer {
        Objects.requireNonNull(type);
        for (float value : new float[]{baseHeight, thickness, detailScale, coverageBias, density})
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Cloud layer parameters must be finite");
        if (Math.abs(baseHeight) > 100000 || thickness < 32 || thickness > 20000
                || detailScale < 128 || detailScale > 40000 || Math.abs(coverageBias) > 1 || density < 0 || density > 4)
            throw new IllegalArgumentException("Cloud layer outside supported range");
    }
    /**
     * Moves the base altitude while preserving thickness, density and noise parameters.
     * @param value absolute target altitude in blocks
     * @return a layer with the new altitude
     */
    public SkyCloudLayer atHeight(float value) { return new SkyCloudLayer(type, value, thickness, detailScale, coverageBias, density); }
    /**
     * Changes the density multiplier while preserving the layer's geometry and profile.
     * @param value density from zero to four inclusive
     * @return a layer with the new density
     */
    public SkyCloudLayer withDensity(float value) { return new SkyCloudLayer(type, baseHeight, thickness, detailScale, coverageBias, value); }
    /**
     * Selects the density profile used by the continuous sky renderer.
     */
    public enum Type {
        /**
         * Cumulus profile; the first cumulus layer is also used for embedded storm clouds.
         */
        CUMULUS,
        /**
         * Sheet-like stratiform cloud profile.
         */
        STRATIFORM,
        /**
         * High, wispy cirrus cloud profile.
         */
        CIRRUS
    }
}

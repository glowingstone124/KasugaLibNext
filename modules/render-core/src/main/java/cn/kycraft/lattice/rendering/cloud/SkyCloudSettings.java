package cn.kycraft.lattice.rendering.cloud;

import java.util.Objects;
import java.util.List;

/**
 * World units and absolute layer altitudes for a sky cloud field.
 *
 * <p>The nine-argument constructor derives three layers; {@code maxHeight} also controls
 * embedded cumulonimbus growth. Settings are immutable; use the {@code with*} methods to
 * derive variants.</p>
 *
 * @param seed deterministic weather seed
 * @param cellSize cloud cell size in blocks
 * @param baseHeight base layer altitude in blocks
 * @param maxHeight vertical growth budget in blocks
 * @param coverage global cloud coverage in [0, 1]
 * @param distance render distance in blocks
 * @param windX wind velocity along X
 * @param windZ wind velocity along Z
 * @param quality quality preset
 * @param layers one to four explicit cloud layers
 * @param rendering optical and sampling settings
 */
public record SkyCloudSettings(int seed, float cellSize, float baseHeight, float maxHeight,
                               float coverage, float distance, float windX, float windZ, Quality quality,
                               List<SkyCloudLayer> layers, SkyCloudRendering rendering) {
    /** Default balanced cloud field. */
    public static final SkyCloudSettings DEFAULT = new SkyCloudSettings(124, 2400, 900, 3000,
            .60f, 30000, 8, 3, Quality.BALANCED);
    /**
     * Default settings with coverage set to {@code 0.38}.
     */
    public static final SkyCloudSettings SCATTERED = DEFAULT.withCoverage(.38f);
    /**
     * Default settings with coverage set to {@code 0.80}.
     */
    public static final SkyCloudSettings CLOUDY = DEFAULT.withCoverage(.80f);
    /**
     * Default settings with coverage set to {@code 0.98}.
     */
    public static final SkyCloudSettings OVERCAST = DEFAULT.withCoverage(.98f);

    /**
     * Creates cumulus, stratiform and cirrus layers from the supplied base altitude and height budget, with the default optical settings.
     * @param seed weather cell seed
     * @param cellSize horizontal weather-cell size in blocks
     * @param baseHeight base altitude in blocks
     * @param maxHeight vertical growth budget in blocks
     * @param coverage global coverage in the inclusive range zero to one
     * @param distance view distance in blocks, from one to fourteen cells
     * @param windX east-west wind in blocks per second
     * @param windZ north-south wind in blocks per second
     * @param quality sampling preset
     * @throws IllegalArgumentException if the values are non-finite or outside the supported ranges
     */
    public SkyCloudSettings(int seed, float cellSize, float baseHeight, float maxHeight, float coverage, float distance, float windX, float windZ, Quality quality) {
        this(seed, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, quality,
                List.of(new SkyCloudLayer(SkyCloudLayer.Type.CUMULUS, baseHeight, Math.max(32, maxHeight * .7f), 5200, 0),
                        new SkyCloudLayer(SkyCloudLayer.Type.STRATIFORM, baseHeight + maxHeight * .6f, Math.max(32, maxHeight * .3f), 3400, -.08f),
                        new SkyCloudLayer(SkyCloudLayer.Type.CIRRUS, baseHeight + maxHeight * 1.5f, Math.max(32, maxHeight * .2f), 8000, -.12f)));
    }

    /**
     * Uses the supplied layers in order and the default optical settings.
     * @param seed weather cell seed
     * @param cellSize horizontal weather-cell size in blocks
     * @param baseHeight base altitude in blocks
     * @param maxHeight vertical growth budget in blocks
     * @param coverage global coverage in the inclusive range zero to one
     * @param distance view distance in blocks, from one to fourteen cells
     * @param windX east-west wind in blocks per second
     * @param windZ north-south wind in blocks per second
     * @param quality sampling preset
     * @param layers one to four ordered layer profiles, copied on construction
     * @throws IllegalArgumentException if values are outside the supported ranges or the layer count is invalid
     */
    public SkyCloudSettings(int seed, float cellSize, float baseHeight, float maxHeight, float coverage, float distance, float windX, float windZ, Quality quality, List<SkyCloudLayer> layers) {
        this(seed, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, quality, layers, SkyCloudRendering.DEFAULT);
    }

    /**
     * Validates the weather and sampling settings and takes an unmodifiable list copy of the supplied layers.
     * @param seed weather cell seed
     * @param cellSize horizontal weather-cell size in blocks
     * @param baseHeight base altitude in blocks
     * @param maxHeight vertical growth budget in blocks
     * @param coverage global coverage in the inclusive range zero to one
     * @param distance view distance in blocks, from one to fourteen cells
     * @param windX east-west wind in blocks per second
     * @param windZ north-south wind in blocks per second
     * @param quality sampling preset
     * @param layers one to four ordered layer profiles
     * @param rendering optical, sampling and temporal controls
     * @throws IllegalArgumentException if values are non-finite, out of range, or the layer count is outside one to four
     * @throws NullPointerException if quality, rendering, a layer or the layer list is null
     */
    public SkyCloudSettings {
        Objects.requireNonNull(quality);
        Objects.requireNonNull(rendering);
        layers = List.copyOf(layers);
        if (layers.isEmpty() || layers.size() > 4) throw new IllegalArgumentException("Cloud field needs 1..4 layers");
        for (float value : new float[]{cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ})
            if (!Float.isFinite(value)) throw new IllegalArgumentException("Cloud settings must be finite");
        if (cellSize < 128 || cellSize > 10000 || maxHeight < 64 || maxHeight > 10000
                || coverage < 0 || coverage > 1 || distance < cellSize || distance > cellSize * 14
                || Math.abs(baseHeight) > 100000 || Math.abs(windX) > 1000 || Math.abs(windZ) > 1000)
            throw new IllegalArgumentException("Cloud field settings outside supported range");
    }
    /**
     * Changes overall cloud coverage while keeping the layer profiles and optical settings.
     * @param value coverage from zero to one inclusive
     * @return a settings copy with the new coverage
     */
    public SkyCloudSettings withCoverage(float value) {
        return new SkyCloudSettings(seed, cellSize, baseHeight, maxHeight, value, distance, windX, windZ, quality, layers, rendering);
    }
    /**
     * Changes the sampling preset used as the fallback for zero-valued rendering overrides.
     * @param value sampling preset
     * @return a settings copy with the new preset
     */
    public SkyCloudSettings withQuality(Quality value) {
        return new SkyCloudSettings(seed, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, value, layers, rendering);
    }
    /**
     * Changes the deterministic weather seed without altering layer definitions.
     * @param value new seed
     * @return a settings copy with the new seed
     */
    public SkyCloudSettings withSeed(int value) {
        return new SkyCloudSettings(value, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, quality, layers, rendering);
    }
    /**
     * Replaces the ordered layer profiles and retains the existing optical settings.
     * @param value one to four layers
     * @return a settings copy holding an unmodifiable copy of the layers
     */
    public SkyCloudSettings withLayers(List<SkyCloudLayer> value) {
        return new SkyCloudSettings(seed, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, quality, value, rendering);
    }
    /**
     * Replaces the optical and temporal controls while preserving the weather and layers.
     * @param value rendering settings
     * @return a settings copy with the supplied controls
     */
    public SkyCloudSettings withRendering(SkyCloudRendering value) {
        return new SkyCloudSettings(seed, cellSize, baseHeight, maxHeight, coverage, distance, windX, windZ, quality, layers, value);
    }
    /**
     * Sets the horizontal field drift.
     * @param x east-west speed in blocks per second
     * @param z north-south speed in blocks per second
     * @return a settings copy with the new wind
     */
    public SkyCloudSettings withWind(float x, float z) {
        return new SkyCloudSettings(seed, cellSize, baseHeight, maxHeight, coverage, distance, x, z, quality, layers, rendering);
    }
    /** Sampling presets trading resolution and step cost for visual fidelity. */
    public enum Quality {
        /**
         * One-third resolution, a 112-step view budget and two light samples.
         */
        FAST(3, 112, 2),
        /**
         * Half resolution, a 160-step view budget and four light samples.
         */
        BALANCED(2, 160, 4),
        /**
         * Full resolution, a 256-step view budget and six light samples.
         */
        HIGH(1, 256, 6);
        /**
         * Default sampling parameters in declaration order: the render-resolution divisor, view-step budget and light-sample count. Explicit rendering overrides take precedence.
         */
        public final int resolutionDivisor, sampleBudget, lightSteps;
        Quality(int divisor, int budget, int lighting) {
            resolutionDivisor = divisor; sampleBudget = budget; lightSteps = lighting;
        }
    }
}

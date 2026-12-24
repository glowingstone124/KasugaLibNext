package cn.kycraft.lattice.rendering.cloud;

import java.util.LinkedHashMap;
import java.util.Objects;

/**
 * A seed-based world weather field sampled through camera-relative windows. A synchronized
 * {@link #tick(double)} advances the shared clock and accumulated horizontal wind; sampling
 * can populate the window cache without moving the field for other cameras.
 */
public final class SkyCloudField {
    /** Number of weather cells along either horizontal axis of a sampled window. */
    public static final int GRID_SIZE = 32;
    /** Number of layer-control planes packed into each weather window. */
    public static final int MAX_LAYERS = 4;
    private final LinkedHashMap<Key, Window> windows = new LinkedHashMap<>(8, .75f, true);
    private SkyCloudSettings settings;
    private double previousTime, time, previousWindX, previousWindZ, windX, windZ;

    /**
     * Creates a field with time and horizontal wind displacement initially zero.
     * @param settings initial world scale, wind, coverage, seed and rendering controls
     * @throws NullPointerException if the settings are null
     */
    public SkyCloudField(SkyCloudSettings settings) { this.settings = Objects.requireNonNull(settings); }
    /**
     * Returns the configuration used to update and sample this field.
     * @return current sky settings
     */
    public synchronized SkyCloudSettings settings() { return settings; }
    /**
     * Applies settings to subsequent updates and observations. A change of seed clears generated
     * windows; the clock and previously accumulated wind displacement are retained.
     * @param value new field settings
     * @throws NullPointerException if the settings are null
     */
    public synchronized void settings(SkyCloudSettings value) {
        Objects.requireNonNull(value);
        if (settings.seed() != value.seed()) windows.clear();
        settings = value;
    }
    /**
     * Advances wind along world X and Z at the current settings' velocities. Retains the preceding
     * time and displacement for interpolation by every observer in the next render.
     * @param seconds elapsed simulation seconds; zero is permitted
     * @throws IllegalArgumentException if elapsed time is negative or nonfinite, or accumulated time or
     * wind displacement would be nonfinite
     */
    public synchronized void tick(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0 || !Double.isFinite(time + seconds))
            throw new IllegalArgumentException("Cloud tick must be finite and nonnegative");
        double nextX = windX + settings.windX() * seconds, nextZ = windZ + settings.windZ() * seconds;
        if (!Double.isFinite(nextX) || !Double.isFinite(nextZ)) throw new IllegalArgumentException("Cloud wind outside supported range");
        previousTime = time; time += seconds;
        previousWindX = windX; previousWindZ = windZ; windX = nextX; windZ = nextZ;
    }
    /**
     * Reports how many distinct seed-and-origin windows the field currently retains.
     * @return number of cached CPU windows, up to eight
     */
    public synchronized int cachedWindowCount() { return windows.size(); }
    /**
     * Selects or generates the weather window around the camera in the wind-translated grid,
     * using the same tick interval for all observers. Interpolates time and wind displacement;
     * rain raises base coverage by up to 0.25, capped at one.
     * @param cameraX observer's absolute world X coordinate
     * @param cameraY observer's absolute world Y coordinate
     * @param cameraZ observer's absolute world Z coordinate
     * @param partialTick finite tick fraction, clamped to [0, 1]
     * @param rain finite rain intensity, clamped to [0, 1]
     * @return weather window, interpolated time, camera-relative origin and effective coverage
     * @throws IllegalArgumentException if an argument is nonfinite or the wind-adjusted horizontal
     * position exceeds the supported cell-coordinate range
     */
    public synchronized Frame sample(double cameraX, double cameraY, double cameraZ, float partialTick, float rain) {
        for (double v : new double[]{cameraX, cameraY, cameraZ, partialTick, rain})
            if (!Double.isFinite(v)) throw new IllegalArgumentException("Cloud observation must be finite");
        // Keep subtraction precise, including near the Minecraft world border.
        double alpha = Math.clamp(partialTick, 0, 1);
        double t = previousTime + (time - previousTime) * alpha;
        double windX = previousWindX + (this.windX - previousWindX) * alpha;
        double windZ = previousWindZ + (this.windZ - previousWindZ) * alpha;
        long cellX = cell((cameraX - windX) / settings.cellSize()), cellZ = cell((cameraZ - windZ) / settings.cellSize());
        var key = new Key(cellX - GRID_SIZE / 2, cellZ - GRID_SIZE / 2, settings.seed());
        var window = windows.computeIfAbsent(key, SkyCloudField::generate);
        if (windows.size() > 8) { var iterator = windows.keySet().iterator(); iterator.next(); iterator.remove(); }
        float coverage = Math.min(1, settings.coverage() + Math.clamp(rain, 0, 1) * .25f);
        return new Frame(settings, window, t, (float) (key.x * (double) settings.cellSize() + windX - cameraX),
                (float) (settings.baseHeight() - cameraY), (float) (key.z * (double) settings.cellSize() + windZ - cameraZ), coverage);
    }
    private static long cell(double value) {
        if (Math.abs(value) > 1e12) throw new IllegalArgumentException("Cloud observer outside supported world range");
        return (long) Math.floor(value);
    }
    private static Window generate(Key key) {
        float[] layout = new float[GRID_SIZE * GRID_SIZE * 4], dimensions = new float[layout.length];
        for (int z = 0; z < GRID_SIZE; z++) for (int x = 0; x < GRID_SIZE; x++) {
            long random = mix((key.x + x) * 0x9e3779b97f4a7c15L ^ (key.z + z) * 0xc2b2ae3d27d4eb4fL ^ key.seed);
            int i = (z * GRID_SIZE + x) * 4;
            layout[i] = (unit(random) - .5f) * .05f; random = mix(random);
            layout[i + 1] = (unit(random) - .5f) * .05f; random = mix(random);
            double worldX = key.x + x, worldZ = key.z + z;
            float moisture = weather(worldX / 3.0 + 17.31, worldZ / 3.0 - 9.73, key.seed) * .7f
                    + weather(worldX / 9.0 - 11.17, worldZ / 9.0 + 21.59, key.seed + 71) * .3f;
            float type = unit(random); int kind = type < .025f && moisture > .48f ? 1 : type < .18f ? 2 : 0;
            random = mix(random);
            // Correlated weather creates cloud banks and large clear regions, not uniform occupancy.
            layout[i + 3] = Math.clamp(.5f + (.5f - moisture) * 2 + (unit(random) - .5f) * .30f, .015f, .985f);
            random = mix(random);
            layout[i + 2] = kind + .025f + weather(worldX / 9, worldZ / 9, key.seed + 113) * .06f + unit(random) * .012f;
            random = mix(random);
            float size = kind == 1 ? .85f + unit(random) * .12f : .18f + (float) Math.pow(unit(random), .85) * .78f;
            dimensions[i] = size; random = mix(random);
            dimensions[i + 2] = size * (.65f + unit(random) * .32f); random = mix(random);
            dimensions[i + 1] = kind == 1 ? .72f + unit(random) * .16f : kind == 2
                    ? size * (.10f + unit(random) * .12f) : size * (.17f + unit(random) * .45f);
            random = mix(random); dimensions[i + 3] = unit(random) * (float) (Math.PI * 2);
            float cosine = Math.abs((float) Math.cos(dimensions[i + 3])), sine = Math.abs((float) Math.sin(dimensions[i + 3]));
            float fit = Math.min(1, .94f / Math.max(cosine * dimensions[i] + sine * dimensions[i + 2],
                    sine * dimensions[i] + cosine * dimensions[i + 2]));
            dimensions[i] *= fit; dimensions[i + 2] *= fit;
            // Storm envelopes stay within their weather cell; continuous layers have no such boundary.
            layout[i] *= (float) ((.49 - (cosine * dimensions[i] + sine * dimensions[i + 2]) * .5) / .025);
            layout[i + 1] *= (float) ((.49 - (sine * dimensions[i] + cosine * dimensions[i + 2]) * .5) / .025);
        }
        float[] weatherLayers = new float[GRID_SIZE * GRID_SIZE * MAX_LAYERS * 4];
        for (int layer = 0; layer < MAX_LAYERS; layer++) for (int z = 0; z < GRID_SIZE; z++) for (int x = 0; x < GRID_SIZE; x++) {
            double wx = key.x + x + .5, wz = key.z + z + .5;
            int i = ((layer * GRID_SIZE + z) * GRID_SIZE + x) * 4, seed = key.seed + layer * 977;
            // Smooth controls, independent per layer. Bodies may span any number of weather cells.
            weatherLayers[i] = weather(wx / 3 + 17.31, wz / 3 - 9.73, seed) * .65f
                    + weather(wx / 9 - 11.17, wz / 9 + 21.59, seed + 71) * .35f;
            weatherLayers[i + 1] = weather(wx / 2.5 + 7.19, wz / 2.5 - 3.41, seed + 151);
            weatherLayers[i + 2] = weather(wx / 7, wz / 7, seed + 113);
            weatherLayers[i + 3] = weather(wx / 4 - 13.7, wz / 4 + 19.3, seed + 227);
        }
        return new Window(key, layout, dimensions, weatherLayers);
    }
    private static float weather(double x, double z, int seed) {
        long ix = (long) Math.floor(x), iz = (long) Math.floor(z);
        float fx = (float) (x - ix), fz = (float) (z - iz);
        fx = fx * fx * (3 - 2 * fx); fz = fz * fz * (3 - 2 * fz);
        float a = weatherCorner(ix, iz, seed), b = weatherCorner(ix + 1, iz, seed);
        float c = weatherCorner(ix, iz + 1, seed), d = weatherCorner(ix + 1, iz + 1, seed);
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }
    private static float weatherCorner(long x, long z, int seed) {
        return unit(mix(x * 0x9e3779b97f4a7c15L ^ z * 0xc2b2ae3d27d4eb4fL ^ seed));
    }
    private static long mix(long value) {
        value = (value ^ value >>> 30) * 0xbf58476d1ce4e5b9L;
        value = (value ^ value >>> 27) * 0x94d049bb133111ebL;
        return value ^ value >>> 31;
    }
    private static float unit(long value) { return (value >>> 40) * 0x1.0p-24f; }
    /**
     * Identity of a generated weather window, independent of an individual viewer or world-unit scale.
     * @param x world grid X coordinate of the first cell in this window
     * @param z world grid Z coordinate of the first cell in this window
     * @param seed procedural weather seed
     */
    public record Key(long x, long z, int seed) {}
    /**
     * Immutable CPU weather samples for a square of world-grid cells. Adjacent windows generated
     * with the same seed agree on their overlapping cells. Use scalar reads for inspection or
     * request packed copies for texture upload.
     */
    public static final class Window {
        private final Key key;
        private final float[] layout, dimensions, weatherLayers;
        private Window(Key key, float[] layout, float[] dimensions, float[] weatherLayers) {
            this.key = key; this.layout = layout; this.dimensions = dimensions; this.weatherLayers = weatherLayers;
        }
        /**
         * Returns the world-grid origin and seed used to generate these arrays.
         * @return reusable window identity
         */
        public Key key() { return key; }
        /**
         * Copies four placement channels per cell: X/Z offsets in cell units, packed kind and base-height
         * fraction, and the coverage threshold. X varies fastest; offset zero is cell (0, 0).
         * @return a fresh packed RGBA array for the placement texture
         */
        public float[] layout() { return layout.clone(); }
        /**
         * Copies four shape channels per cell: relative width, height and depth, followed by yaw in
         * radians. Width and depth scale with cell size, height with the field's maximum height.
         * @return a fresh packed RGBA array in the same cell order as {@link #layout()}
         */
        public float[] dimensions() { return dimensions.clone(); }
        /**
         * Copies the smooth four-channel weather controls for every layer. Layer planes are contiguous;
         * within a plane X varies fastest, then Z, with four consecutive channels per cell.
         * @return a fresh array of {@code MAX_LAYERS * GRID_SIZE * GRID_SIZE * 4} floats
         */
        public float[] weatherLayers() { return weatherLayers.clone(); }
        /**
         * Reads one layer-control component directly from the packed window.
         * @param layer layer index from 0 inclusive to {@link #MAX_LAYERS} exclusive
         * @param x local cell X coordinate, 0 inclusive to {@link #GRID_SIZE} exclusive
         * @param z local cell Z coordinate, 0 inclusive to {@link #GRID_SIZE} exclusive
         * @param channel component index from 0 through 3
         * @return the weather-control value at the specified local cell and layer
         */
        public float weather(int layer, int x, int z, int channel) {
            return weatherLayers[((layer * GRID_SIZE + z) * GRID_SIZE + x) * 4 + channel];
        }
        /**
         * Reads one placement component directly from the window represented by {@link #layout()}.
         * @param x local cell X coordinate, 0 inclusive to {@link #GRID_SIZE} exclusive
         * @param z local cell Z coordinate, 0 inclusive to {@link #GRID_SIZE} exclusive
         * @param channel component index from 0 through 3
         * @return the requested placement component
         */
        public float value(int x, int z, int channel) { return layout[(z * GRID_SIZE + x) * 4 + channel]; }
        /**
         * Counts cells whose stored placement threshold is strictly below the given coverage. This
         * measures cell occupancy, distinct from the continuous layers' visible area.
         * @param coverage threshold to compare against the stored placement values
         * @return count from zero to {@code GRID_SIZE * GRID_SIZE}
         */
        public int weatherCellCount(float coverage) {
            int count = 0;
            for (int i = 3; i < layout.length; i += 4) if (layout[i] < coverage) count++;
            return count;
        }
    }
    /**
     * Inputs for one camera-relative view of the sky field; the weather window can be reused for
     * another sample with the same grid key.
     * @param settings field and rendering controls
     * @param window weather data at the selected grid origin
     * @param timeSeconds interpolated simulation time in seconds
     * @param originX world X of the wind-shifted window origin minus the camera X, in world units
     * @param baseY cloud base height minus the camera Y, in world units
     * @param originZ world Z of the wind-shifted window origin minus the camera Z, in world units
     * @param coverage effective coverage for this observation, including the rain adjustment when sampled
     */
    public record Frame(SkyCloudSettings settings, Window window, double timeSeconds,
                        float originX, float baseY, float originZ, float coverage) {
        /**
         * Counts cells below this frame's effective coverage threshold.
         * @return diagnostic occupancy of the sampled window
         */
        public int weatherCellCount() { return window.weatherCellCount(coverage); }
    }
}

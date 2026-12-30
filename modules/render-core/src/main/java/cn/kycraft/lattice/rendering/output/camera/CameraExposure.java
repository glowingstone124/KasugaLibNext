package cn.kycraft.lattice.rendering.output.camera;

import java.util.Objects;

/**
 * A bounded, time-based exposure for a single camera. Feed in a scene's linear mean luminance
 * or an analytic estimate of it. Multiply the selected linear colour layers by the returned
 * gain before tone mapping. The first measurement takes effect immediately.
 *
 * <p>Own one instance per independent view on its rendering thread. Settings can be shared.
 * This class stores no frame data and allocates no objects while adapting.
 */
public final class CameraExposure {
    private static final double LN_2 = Math.log(2.0);
    private final Settings settings;
    private boolean initialized;
    private long last;
    private double stops;

    /**
     * Exposure response shared by cameras or metering passes. Positive stops brighten the image.
     * A half-life of zero follows the target immediately on the next positive time step.
     *
     * @param key linear luminance to display at unit gain, usually 0.18 for middle grey
     * @param minimumEv lower bound in stops relative to unit gain, between −32 and 32
     * @param maximumEv upper bound in stops, at least {@code minimumEv} and at most 32
     * @param darkenSeconds seconds to close half the gap in stops when a bright source enters
     * @param brightenSeconds seconds to close half the gap in stops when the source leaves
     */
    public record Settings(double key, double minimumEv, double maximumEv,
                           double darkenSeconds, double brightenSeconds) {
        /**
         * Validates the response parameters.
         *
         * @throws IllegalArgumentException for non-finite values, a non-positive key, unordered or
         *         out-of-range bounds, or a negative half-life
         */
        public Settings {
            if (!(key > 0) || !Double.isFinite(key)) throw new IllegalArgumentException("Invalid luminance key");
            if (!(minimumEv >= -32 && maximumEv <= 32 && minimumEv <= maximumEv)) {
                throw new IllegalArgumentException("Invalid exposure range");
            }
            if (darkenSeconds < 0 || brightenSeconds < 0 ||
                    !Double.isFinite(darkenSeconds) || !Double.isFinite(brightenSeconds)) {
                throw new IllegalArgumentException("Invalid adaptation half-life");
            }
        }

        /**
         * Computes the clamped exposure correction for a steady scene. Black selects maximum exposure.
         *
         * @param luminance non-negative linear luminance in the same units as the key
         * @return target in stops
         * @throws IllegalArgumentException if the measurement is negative or non-finite
         */
        public double targetEv(double luminance) {
            if (!Double.isFinite(luminance) || luminance < 0) {
                throw new IllegalArgumentException("Invalid luminance");
            }
            if (luminance == 0) return maximumEv;
            return Math.clamp((Math.log(key) - Math.log(luminance)) / LN_2, minimumEv, maximumEv);
        }

        /**
         * Returns the interpolation weight for a linear mix in stops, including on the GPU.
         *
         * @param elapsedNanos elapsed monotonic time in nanoseconds, a non-positive step holds the state
         * @param darkening true for decreasing gain, false for increasing gain
         * @return fraction of the remaining gap to traverse, between zero and one
         */
        public double response(long elapsedNanos, boolean darkening) {
            if (elapsedNanos <= 0) return 0;
            double halfLife = darkening ? darkenSeconds : brightenSeconds;
            if (halfLife == 0) return 1;
            return -Math.expm1(-LN_2 * (elapsedNanos * 1e-9) / halfLife);
        }
    }

    /**
     * Creates an unmetered camera at unit gain.
     *
     * @param settings response to apply for the lifetime of this camera
     */
    public CameraExposure(Settings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Samples once at a monotonic timestamp. Duplicate and older timestamps keep the last value.
     *
     * @param luminance current non-negative linear mean luminance
     * @param nowNanos monotonic time, for example from {@link System#nanoTime()}
     * @return linear gain for this frame, equal to two raised to the adapted exposure in stops
     * @throws IllegalArgumentException if the measurement is negative or non-finite
     */
    public double update(double luminance, long nowNanos) {
        double target = settings.targetEv(luminance);
        if (!initialized) {
            initialized = true;
            last = nowNanos;
            stops = target;
        } else if (nowNanos - last > 0) {
            stops += (target - stops) * settings.response(nowNanos - last, target < stops);
            last = nowNanos;
        }
        return Math.pow(2, stops);
    }

    /** @return the current exposure in stops, or zero before the first measurement */
    public double ev() {
        return stops;
    }

    /** Starts a new shot at unit gain. Its first measurement will take effect immediately. */
    public void reset() {
        initialized = false;
        stops = 0;
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic.math;

import com.mojang.serialization.Codec;
import java.util.Map;

/**
 * Maps a normalized time fraction to interpolation progress between two keyframes.
 * Linear, quadratic, cubic and sinusoidal curves stay inside the segment for normalized inputs;
 * back and elastic curves can pass its endpoints. The bounce curve instead rises
 * to the endpoint and dips toward the start with successively smaller rebounds.
 *
 * <p>The fixed linear, quadratic, cubic and sinusoidal factories return shared instances.
 * The named codec recognizes registry instances by identity; use {@link #byName(String)}
 * when a particular wire name must survive encoding.
 */
@FunctionalInterface
public interface Easing {

    /**
     * Maps the caller's normalized position within a segment to the progress used by interpolation.
     *
     * @param t input fraction of the segment, normally from zero to one
     * @return eased progress, which may overshoot the endpoints for some curves
     */
    float apply(float t);

    //region standard easings (no parameters, shared singletons)

    /**
     * Leaves progress unchanged.
     *
     * @return the shared linear curve
     */
    static Easing linear() {
        return LINEAR;
    }

    /**
     * Builds the quintic from zero to one with prescribed endpoint slopes and accelerations.
     * Convert physical velocity to normalized slope by multiplying by segment duration and
     * dividing by value delta; acceleration uses duration squared. Match physical boundary
     * derivatives across segments to preserve continuity.
     *
     * @param startVelocity first derivative at normalized time zero
     * @param endVelocity first derivative at normalized time one
     * @param startAcceleration second derivative at normalized time zero
     * @param endAcceleration second derivative at normalized time one
     * @return a curve satisfying those endpoint conditions
     * @throws IllegalArgumentException if any derivative is non-finite
     */
    static Easing quinticHermite(double startVelocity, double endVelocity,
                                 double startAcceleration, double endAcceleration) {
        if (!Double.isFinite(startVelocity) || !Double.isFinite(endVelocity)
                || !Double.isFinite(startAcceleration) || !Double.isFinite(endAcceleration))
            throw new IllegalArgumentException("Hermite derivatives must be finite");
        double a1 = startVelocity, a2 = .5 * startAcceleration;
        double position = 1 - a1 - a2;
        double velocity = endVelocity - a1 - 2 * a2;
        double acceleration = endAcceleration - 2 * a2;
        double a3 = 10 * position - 4 * velocity + .5 * acceleration;
        double a4 = -15 * position + 7 * velocity - acceleration;
        double a5 = 6 * position - 3 * velocity + .5 * acceleration;
        return t -> (float) (t * (a1 + t * (a2 + t * (a3 + t * (a4 + t * a5)))));
    }

    /**
     * Accelerates from rest along the quadratic curve {@code t * t}.
     *
     * @return the shared quadratic ease-in
     */
    static Easing easeInQuad() {
        return EASE_IN_QUAD;
    }

    /**
     * Starts quickly and decelerates to rest, returning {@code 1 - (1 - t)²}.
     *
     * @return the shared quadratic ease-out
     */
    static Easing easeOutQuad() {
        return EASE_OUT_QUAD;
    }

    /**
     * Accelerates for the first half, then decelerates by the mirrored quadratic curve.
     *
     * @return the shared symmetric quadratic ease
     */
    static Easing easeInOutQuad() {
        return EASE_IN_OUT_QUAD;
    }

    /**
     * Starts with zero slope and acceleration, then grows as {@code t³}.
     *
     * @return the shared cubic ease-in
     */
    static Easing easeInCubic() {
        return EASE_IN_CUBIC;
    }

    /**
     * Slows toward the endpoint with cubic remaining distance, {@code (1 - t)³}.
     *
     * @return the shared cubic ease-out
     */
    static Easing easeOutCubic() {
        return EASE_OUT_CUBIC;
    }

    /**
     * Joins cubic acceleration and deceleration at the middle of the segment.
     *
     * @return the shared symmetric cubic ease
     */
    static Easing easeInOutCubic() {
        return EASE_IN_OUT_CUBIC;
    }

    /**
     * Starts at rest and accelerates along a quarter cosine.
     *
     * @return the shared sinusoidal ease-in
     */
    static Easing easeInSine() {
        return EASE_IN_SINE;
    }

    /**
     * Slows to a stop along a rising quarter sine.
     *
     * @return the shared sinusoidal ease-out
     */
    static Easing easeOutSine() {
        return EASE_OUT_SINE;
    }

    /**
     * Uses half a cosine wave to move smoothly between two resting endpoints.
     *
     * @return the shared symmetric sinusoidal ease
     */
    static Easing easeInOutSine() {
        return EASE_IN_OUT_SINE;
    }

    //endregion

    //region parameterized easings

    /**
     * Uses {@link #DEFAULT_BACK_OVERSHOOT} for a symmetric backward anticipation and overshoot.
     *
     * @return the default back curve
     */
    static Easing back() {
        return easeInOutBack(DEFAULT_BACK_OVERSHOOT);
    }

    /**
     * Uses the symmetric back curve with the supplied coefficient; equivalent to {@link #easeInOutBack(float)}.
     *
     * @param overshoot coefficient controlling the backtracking and overshoot
     * @return the configured back curve
     */
    static Easing back(float overshoot) {
        return easeInOutBack(overshoot);
    }

    /**
     * Accelerates away from the starting value and decelerates beyond the end before settling.
     * A zero coefficient gives a cubic ease-in/out without the excursion.
     *
     * @param overshoot coefficient for the excursion around the endpoints
     * @return the symmetric back curve for this coefficient
     */
    static Easing easeInOutBack(float overshoot) {
        return t -> backFn(t, overshoot);
    }

    /**
     * Uses the default spring amplitude and period for a symmetric oscillation around the endpoints.
     *
     * @return the default elastic curve
     */
    static Easing elastic() {
        return easeInOutElastic(DEFAULT_ELASTIC_AMPLITUDE, DEFAULT_ELASTIC_PERIOD);
    }

    /**
     * Configures the oscillation used by {@link #easeInOutElastic(float, float)}.
     *
     * @param amplitude oscillation amplitude; values below one use one
     * @param period oscillation period in normalized time; nonpositive values use the default
     * @return the configured elastic curve
     */
    static Easing elastic(float amplitude, float period) {
        return easeInOutElastic(amplitude, period);
    }

    /**
     * Oscillates around the endpoints with an exponential envelope. At or before time zero
     * it returns zero; at or after time one it returns one.
     *
     * @param amplitude oscillation amplitude, with one as its lower bound
     * @param period oscillation period in normalized time; nonpositive values use {@link #DEFAULT_ELASTIC_PERIOD}
     * @return the symmetric elastic curve
     */
    static Easing easeInOutElastic(float amplitude, float period) {
        return t -> elasticFn(t, amplitude, period);
    }

    /**
     * Uses four segments: the initial rise, then three progressively shallower dips.
     *
     * @return the default bounce curve
     */
    static Easing bounce() {
        return easeOutBounce(DEFAULT_BOUNCE_COUNT);
    }

    /**
     * Configures the same segmented rebound as {@link #easeOutBounce(float)}.
     *
     * @param bounces requested number of segments, rounded to an integer with a minimum of one
     * @return the configured bounce curve
     */
    static Easing bounce(float bounces) {
        return easeOutBounce(bounces);
    }

    /**
     * Rises quadratically to one, then follows successively shallower parabolic dips.
     * With one segment it is a single quadratic rise. Times at or below zero give zero;
     * times at or above one give one.
     *
     * @param bounces number of equal-duration segments, rounded with {@link Math#round(float)} and bounded below by one
     * @return the segmented bounce curve
     */
    static Easing easeOutBounce(float bounces) {
        return t -> bounceFn(t, Math.max(1, Math.round(bounces)));
    }

    //endregion

    //region constants and implementations

    /**
     * Back-curve coefficient used by {@link #back()}.
     */
    float DEFAULT_BACK_OVERSHOOT = 1.70158f;
    /**
     * Amplitude used by {@link #elastic()}.
     */
    float DEFAULT_ELASTIC_AMPLITUDE = 1f;
    /**
     * Default normalized oscillation period, also used when a nonpositive period is supplied.
     */
    float DEFAULT_ELASTIC_PERIOD = 0.3f;
    /**
     * Default number of equal-duration bounce segments, including the initial rise.
     */
    int DEFAULT_BOUNCE_COUNT = 4;

    /**
     * Identity curve: output equals the input fraction.
     */
    Easing LINEAR = Easing::linearFn;
    /**
     * Quadratic acceleration from a zero initial slope.
     */
    Easing EASE_IN_QUAD = Easing::easeInQuadFn;
    /**
     * Quadratic deceleration to a zero final slope.
     */
    Easing EASE_OUT_QUAD = Easing::easeOutQuadFn;
    /**
     * Two mirrored quadratic segments meeting at half progress.
     */
    Easing EASE_IN_OUT_QUAD = Easing::easeInOutQuadFn;
    /**
     * Cubic acceleration from a flat start.
     */
    Easing EASE_IN_CUBIC = Easing::easeInCubicFn;
    /**
     * Cubic deceleration to a flat finish.
     */
    Easing EASE_OUT_CUBIC = Easing::easeOutCubicFn;
    /**
     * Two mirrored cubic segments meeting at half progress.
     */
    Easing EASE_IN_OUT_CUBIC = Easing::easeInOutCubicFn;
    /**
     * Rising quarter-cosine offset with a flat start.
     */
    Easing EASE_IN_SINE = Easing::easeInSineFn;
    /**
     * Rising quarter sine with a flat finish.
     */
    Easing EASE_OUT_SINE = Easing::easeOutSineFn;
    /**
     * Half-cosine ramp with zero slope at both endpoints.
     */
    Easing EASE_IN_OUT_SINE = Easing::easeInOutSineFn;

    private static float linearFn(float t) {
        return t;
    }

    private static float easeInQuadFn(float t) {
        return t * t;
    }

    private static float easeOutQuadFn(float t) {
        return t * (2f - t);
    }

    private static float easeInOutQuadFn(float t) {
        return t < 0.5f ? 2f * t * t : -1f + (4f - 2f * t) * t;
    }

    private static float easeInCubicFn(float t) {
        return t * t * t;
    }

    private static float easeOutCubicFn(float t) {
        return 1f - (1f - t) * (1f - t) * (1f - t);
    }

    private static float easeInOutCubicFn(float t) {
        return t < 0.5f ? 4f * t * t * t : 1f - (float) Math.pow(-2f * t + 2f, 3f) / 2f;
    }

    private static float easeInSineFn(float t) {
        return 1f - (float) Math.cos(t * (Math.PI / 2f));
    }

    private static float easeOutSineFn(float t) {
        return (float) Math.sin(t * (Math.PI / 2f));
    }

    private static float easeInOutSineFn(float t) {
        return -(float) (Math.cos(Math.PI * t) - 1f) / 2f;
    }

    private static float backFn(float t, float overshoot) {
        float c2 = overshoot * 1.525f;
        if (t < 0.5f) {
            return (float) (Math.pow(2f * t, 2f) * ((c2 + 1f) * 2f * t - c2) / 2f);
        }
        float x = 2f * t - 2f;
        return (float) ((Math.pow(x, 2f) * ((c2 + 1f) * x + c2) + 2f) / 2f);
    }

    private static float elasticFn(float t, float amplitude, float period) {
        if (t <= 0f) {
            return 0f;
        }
        if (t >= 1f) {
            return 1f;
        }
        float a = amplitude < 1f ? 1f : amplitude;
        float p = period <= 0f ? DEFAULT_ELASTIC_PERIOD : period;
        float s = a < 1f ? p / 4f : (float) (p * Math.asin(1f / a) / (2f * Math.PI));
        float x = 2f * t - 1f;
        if (t < 0.5f) {
            return -0.5f * (float) (a * Math.pow(2f, 10f * x) * Math.sin((x - s) * (2f * Math.PI / p)));
        }
        return 0.5f * (float) (a * Math.pow(2f, -10f * x) * Math.sin((x - s) * (2f * Math.PI / p))) + 1f;
    }

    private static float bounceFn(float t, int bounces) {
        if (t <= 0f) {
            return 0f;
        }
        if (t >= 1f) {
            return 1f;
        }
        if (bounces <= 1) {
            return t * t;
        }
        float seg = t * bounces;
        int k = (int) Math.min(Math.floor(seg), bounces - 1f);
        float u = seg - k;
        if (k == 0) {
            return u * u;
        }
        // Bounce k: drops from 1 to the dip, then rises back to 1 (parabola vertex at segment middle).
        float dip = 1f - (float) Math.pow(0.25, k);
        float twoU1 = 2f * u - 1f;
        return dip + (1f - dip) * twoU1 * twoU1;
    }

    //endregion

    //region named registry (AnimationClip codec support)

    /**
     * Encodes the identity-based registry name as a string. Unknown strings decode to linear;
     * an unregistered curve also encodes as {@code "linear"}.
     */
    Codec<Easing> CODEC = Codec.STRING.xmap(name -> {
        Easing easing = byName(name);
        return easing == null ? linear() : easing;
    }, Easing::nameOf);

    /**
     * Immutable mapping from canonical snake_case names to the curve instances used by {@link #CODEC}.
     */
    Map<String, Easing> NAMED = Map.ofEntries(
            Map.entry("linear", linear()),
            Map.entry("ease_in_quad", easeInQuad()),
            Map.entry("ease_out_quad", easeOutQuad()),
            Map.entry("ease_in_out_quad", easeInOutQuad()),
            Map.entry("ease_in_cubic", easeInCubic()),
            Map.entry("ease_out_cubic", easeOutCubic()),
            Map.entry("ease_in_out_cubic", easeInOutCubic()),
            Map.entry("ease_in_sine", easeInSine()),
            Map.entry("ease_out_sine", easeOutSine()),
            Map.entry("ease_in_out_sine", easeInOutSine()),
            Map.entry("back", back()),
            Map.entry("elastic", elastic()),
            Map.entry("bounce", bounce())
    );

    /**
     * Looks up a registered curve using its exact, case-sensitive {@link #NAMED} key.
     *
     * @param name canonical snake_case name
     * @return the registered curve, or {@code null} for an unknown name
     * @throws NullPointerException if the name is null
     */
    static Easing byName(String name) {
        return NAMED.get(name);
    }

    /**
     * Finds the name of an exact registry instance. For a serializable default back,
     * elastic or bounce curve, use the corresponding entry of {@link #NAMED}.
     *
     * @param easing curve to identify
     * @return the registered key, or {@code "linear"} for any unregistered instance or null
     */
    static String nameOf(Easing easing) {
        for (Map.Entry<String, Easing> entry : NAMED.entrySet()) {
            if (entry.getValue() == easing) {
                return entry.getKey();
            }
        }
        return "linear";
    }

    //endregion
}

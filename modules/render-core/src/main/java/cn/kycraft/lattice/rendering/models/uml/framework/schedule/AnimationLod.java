package cn.kycraft.lattice.rendering.models.uml.framework.schedule;

/**
 * Optional policy for less frequent render interpolation. A model qualifies only when it meets
 * both the distance threshold and projected-size bound; simulation and gameplay ticks are independent.
 * @param distance finite nonnegative world-space distance at which reduced sampling is eligible
 * @param screenFraction upper bound on the projected screen fraction, greater than zero and at most one
 * @param interval minimum interval in consecutive render frames between reduced samples
 */
public record AnimationLod(float distance, float screenFraction, int interval) {
    /**
     * Standard policy that requests full-rate sampling regardless of distance or projected size.
     */
    public static final AnimationLod EVERY_FRAME = new AnimationLod(0, 1, 1);

    /**
     * Validates the distance, screen fraction and frame interval.
     * @param distance nonnegative, finite world-space threshold
     * @param screenFraction finite projected fraction in (0, 1]
     * @param interval number of render frames, at least one
     * @throws IllegalArgumentException if any setting is out of range or non-finite
     */
    public AnimationLod {
        if (!Float.isFinite(distance) || distance < 0 || !Float.isFinite(screenFraction)
                || screenFraction <= 0 || screenFraction > 1 || interval < 1) {
            throw new IllegalArgumentException("Expected distance >= 0, screen fraction in (0, 1] and interval >= 1");
        }
    }

    /**
     * Checks eligibility for this policy. The distance and size thresholds are inclusive and
     * the projected size must be positive.
     * @param distanceSquared squared camera-to-model distance in world units
     * @param projectedFraction projected fraction of the screen
     * @return true when the configured interval exceeds one and both thresholds are met
     */
    public boolean reduced(double distanceSquared, double projectedFraction) {
        return interval > 1 && distanceSquared >= (double) distance * distance
                && projectedFraction > 0 && projectedFraction <= screenFraction;
    }

    /**
     * Stores one shared sampling decision per frame. A full-rate view arriving after an initial
     * reduced observation affects the next frame; it does not change the answer already returned for this one.
     */
    public static final class Tracker {
        private long observed = Long.MIN_VALUE;
        private long sampled;
        private boolean near;
        private boolean due;

        /**
         * Obtains the sample decision for this frame token. A new nonconsecutive frame, an earlier
         * full-rate view, a current full-rate first observation, or an expired interval requests a sample.
         * Multiple views of the same frame share the cached decision.
         * @param frame logical render-frame number
         * @param policy animation LOD policy whose interval applies
         * @param reduced whether this view qualifies for reduced sampling
         * @return true when this frame is due to sample
         */
        public boolean observe(long frame, AnimationLod policy, boolean reduced) {
            if (frame != observed) {
                due = frame != observed + 1 || near || !reduced || frame - sampled >= policy.interval();
                if (due) sampled = frame;
                observed = frame;
                near = false;
            }
            near |= !reduced;
            return due;
        }
    }
}

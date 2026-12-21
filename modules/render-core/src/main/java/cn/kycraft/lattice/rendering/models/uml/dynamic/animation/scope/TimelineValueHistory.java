package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Holds committed samples for render interpolation on an elapsed logical clock.
 *
 * <p>The playback adapter appends samples in chronological order and chooses the retention
 * window. Times are in elapsed seconds on that clock, and sample values are held by reference.
 *
 * @param <T> sample value type
 */
public final class TimelineValueHistory<T> {

    private static final double TIME_EPSILON = 1.0e-6;

    private final List<TimedValue<T>> values = new ArrayList<>();
    private RenderFrameToken lastFrame;

    /**
     * Appends samples in the supplied order. A sample equal to the current tail is skipped;
     * another value at the same timestamp is retained.
     *
     * @param samples non-null, time-ordered list of non-null samples to append
     */
    public void append(List<TimedValue<T>> samples) {
        Objects.requireNonNull(samples, "samples");
        for (TimedValue<T> sample : samples) {
            if (values.isEmpty() || !values.getLast().equals(sample)) {
                values.add(sample);
            }
        }
    }

    /**
     * Drops samples older than the cutoff minus one microsecond. The frame token is retained.
     *
     * @param time retention cutoff in elapsed seconds
     */
    public void retainFrom(double time) {
        values.removeIf(entry -> entry.time() < time - TIME_EPSILON);
    }

    /**
     * Resolves a value for an elapsed time from the retained samples.
     *
     * <p>A request more than one microsecond before the first sample holds that sample's value.
     * Otherwise, a match within one microsecond of a timestamp takes the last matching sample
     * in append order. With no timestamp match, the first neighboring pair that brackets the
     * request supplies the blend. When there is no bracket or the blend returns {@code null},
     * the last retained value is used.
     *
     * @param time requested render time in elapsed seconds
     * @param blend non-null callback for interpolation between neighboring samples
     * @return resolved value, or {@code null} when no samples are retained
     */
    public T resolve(double time, Blend<T> blend) {
        Objects.requireNonNull(blend, "blend");
        if (values.isEmpty()) {
            return null;
        }
        TimedValue<T> first = values.getFirst();
        if (time < first.time() - TIME_EPSILON) {
            return first.value();
        }
        T exact = exactValue(time);
        if (exact != null) {
            return exact;
        }
        T interpolated = interpolate(time, blend);
        return interpolated == null ? values.getLast().value() : interpolated;
    }

    private T exactValue(double time) {
        T exact = null;
        for (TimedValue<T> candidate : values) {
            if (Math.abs(candidate.time() - time) <= TIME_EPSILON) {
                exact = candidate.value();
            }
        }
        return exact;
    }

    private T interpolate(double time, Blend<T> blend) {
        for (int index = 1; index < values.size(); index++) {
            TimedValue<T> left = values.get(index - 1);
            TimedValue<T> right = values.get(index);
            if (left.time() <= time && time <= right.time()) {
                double span = right.time() - left.time();
                float alpha = span == 0.0
                        ? 1.0f : (float) ((time - left.time()) / span);
                return blend.between(left.value(), right.value(), alpha);
            }
        }
        return null;
    }

    /**
     * Clears the samples and resets the last frame token.
     */
    public void clear() {
        values.clear();
        lastFrame = null;
    }

    /**
     * Clears the history, then runs an additional reset on the calling thread.
     *
     * @param additionalReset non-null callback for state owned by the adapter
     * @throws RuntimeException if the callback fails after the history has been cleared
     */
    public void clearWith(Runnable additionalReset) {
        Objects.requireNonNull(additionalReset, "additionalReset");
        clear();
        additionalReset.run();
    }

    /**
     * Checks whether there are samples available for rendering.
     *
     * @return whether no samples are currently retained
     */
    public boolean isEmpty() {
        return values.isEmpty();
    }

    /**
     * Records the frame token when it differs from the last accepted token.
     *
     * @param frame non-null identity of the frame to render
     * @return whether this call recorded a token different from the previous one
     */
    public boolean beginFrame(RenderFrameToken frame) {
        Objects.requireNonNull(frame, "frame");
        if (frame.equals(lastFrame)) {
            return false;
        }
        lastFrame = frame;
        return true;
    }

    /**
     * Resolves the frame's supplied elapsed time when samples are available and the frame
     * token differs from the last accepted token.
     *
     * <p>An empty history leaves the token available for a later call. With retained samples,
     * the token is recorded before reading its time, so a missing input still consumes the
     * token for subsequent calls with that same token.
     *
     * @param context render frame identity and typed frame inputs
     * @param timeKey key of the elapsed-time input in seconds
     * @param missingTimeMessage exception message to use when that input is absent
     * @param blend non-null callback for interpolation between neighboring samples
     * @return the resolved value, or an empty optional for an empty history or repeated token
     * @throws IllegalArgumentException if a newly recorded frame is missing its time input
     */
    public Optional<T> resolveFrame(
            RenderSampleContext context,
            FrameInputKey<Double> timeKey,
            String missingTimeMessage,
            Blend<T> blend
    ) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(timeKey, "timeKey");
        if (isEmpty() || !beginFrame(context.frameToken())) {
            return Optional.empty();
        }
        double time = context.frameInputs().value(timeKey).orElseThrow(
                () -> new IllegalArgumentException(missingTimeMessage));
        return Optional.ofNullable(resolve(time, blend));
    }

    /**
     * Combines the values of two neighboring samples for interpolation.
     *
     * @param <T> sample and result type
     */
    @FunctionalInterface
    public interface Blend<T> {

        /**
         * Produces the value at an interpolation fraction within a sample interval.
         *
         * @param left value from the earlier sample
         * @param right value from the later sample
         * @param alpha fraction from the earlier to the later time, in the range zero to one
         * @return blended value, or {@code null} to use the last retained value
         */
        T between(T left, T right, float alpha);
    }

    /**
     * Associates a value reference with its elapsed logical time.
     *
     * @param <T> sample value type
     * @param time elapsed sample time in seconds
     * @param value value reference stored at that time
     */
    public record TimedValue<T>(double time, T value) {

        /**
         * Creates a timed value without copying the value itself.
         *
         * @param time finite, non-negative elapsed time in seconds
         * @param value non-null value reference
         * @throws IllegalArgumentException if the time is negative or non-finite
         */
        public TimedValue {
            if (!Double.isFinite(time) || time < 0.0) {
                throw new IllegalArgumentException("time must be finite and non-negative");
            }
            Objects.requireNonNull(value, "value");
        }
    }
}

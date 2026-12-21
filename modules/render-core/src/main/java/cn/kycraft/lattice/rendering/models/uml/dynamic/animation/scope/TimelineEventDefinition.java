package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Places one named timeline event at an offset from the start of a playback's source window.
 *
 * <p>The {@link TimeEventScanner} applies the offset to the supplied source range. The source
 * start is eligible, and the source end is exclusive with a floating-point tolerance.
 *
 * @param eventId non-blank ID copied into each observed {@link PlaybackEvent}
 * @param sourceOffsetSeconds finite, non-negative seconds from the source window's start
 */
public record TimelineEventDefinition(String eventId, double sourceOffsetSeconds) {

    /**
     * Defines an offset independently of any particular source window.
     *
     * @param eventId non-null, non-blank event ID
     * @param sourceOffsetSeconds finite, non-negative source offset in seconds
     * @throws NullPointerException if the event ID is null
     * @throws IllegalArgumentException if the ID is blank or the offset is negative or not finite
     */
    public TimelineEventDefinition {
        Objects.requireNonNull(eventId, "eventId");
        if (eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        if (!Double.isFinite(sourceOffsetSeconds) || sourceOffsetSeconds < 0.0) {
            throw new IllegalArgumentException(
                    "sourceOffsetSeconds must be finite and non-negative");
        }
    }
}

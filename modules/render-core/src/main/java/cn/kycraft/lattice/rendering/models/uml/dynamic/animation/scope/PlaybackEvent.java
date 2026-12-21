package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * One observed occurrence of a named event on a playback instance.
 *
 * <p>For {@link TimeEventScanner} output, occurrence numbering starts at one for the definition's
 * first source interval and increases once per source-duration period. The number is relative
 * to that definition, so a scan can first observe an occurrence with a number greater than one.
 *
 * @param instanceId playback instance on which the event was observed
 * @param eventId ID from the timeline event definition
 * @param occurrenceSequence positive occurrence number for the event
 */
public record PlaybackEvent(
        PlaybackInstanceId instanceId,
        String eventId,
        long occurrenceSequence
) {

    /**
     * Records an occurrence with its playback identity and sequence.
     *
     * @param instanceId non-null playback instance ID
     * @param eventId non-null, non-blank event ID
     * @param occurrenceSequence positive occurrence number
     * @throws NullPointerException if the playback identity or event ID is null
     * @throws IllegalArgumentException if the event ID is blank or the sequence is not positive
     */
    public PlaybackEvent {
        Objects.requireNonNull(instanceId, "instanceId");
        Objects.requireNonNull(eventId, "eventId");
        if (eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        if (occurrenceSequence <= 0) {
            throw new IllegalArgumentException("occurrenceSequence must be positive");
        }
    }
}

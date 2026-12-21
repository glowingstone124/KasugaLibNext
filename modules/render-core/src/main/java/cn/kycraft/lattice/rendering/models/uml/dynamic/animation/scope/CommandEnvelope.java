package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Ordering and request identity for one playback command in a {@link CommandTransaction}.
 *
 * <p>When walking a batch, the transaction uses descending priority weight, followed by
 * ascending origin ordinal, command ordinal and request ID. For competing writes to the same
 * playback's scalar field at equal priority, the greater origin ordinal wins, then the greater
 * command ordinal, then the greater request ID. Request IDs use natural string order.
 *
 * @param requestId unique ID for a logical command, reused when submitting that same request again
 * @param priority command's priority category
 * @param originOrdinal non-negative ordering key for the command's origin in the batch
 * @param commandOrdinal non-negative ordering key for the command within that origin
 * @param command playback operation to apply
 */
public record CommandEnvelope(
        String requestId,
        CommandPriority priority,
        int originOrdinal,
        int commandOrdinal,
        PlaybackCommand command
) {

    /**
     * Wraps the command with the supplied ordering keys, keeping the request ID verbatim.
     *
     * @param requestId non-null, non-blank logical request ID
     * @param priority non-null priority category
     * @param originOrdinal non-negative origin ordinal
     * @param commandOrdinal non-negative command ordinal
     * @param command non-null playback operation
     * @throws NullPointerException if the request ID, priority or command is null
     * @throws IllegalArgumentException if the request ID is blank or an ordinal is negative
     */
    public CommandEnvelope {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(priority, "priority");
        Objects.requireNonNull(command, "command");
        if (requestId.isBlank()) {
            throw new IllegalArgumentException("requestId must not be blank");
        }
        if (originOrdinal < 0 || commandOrdinal < 0) {
            throw new IllegalArgumentException("ordinals must be non-negative");
        }
    }
}

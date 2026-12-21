package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;
import java.util.Optional;

/**
 * One command envelope's request ID, optional assigned playback ID, and diagnostic.
 *
 * <p>The containing {@link CommandCommit} list identifies whether this submission applied,
 * rejected, reused, or skipped the command.
 *
 * @param requestId identity of the command request
 * @param assignedInstanceId newly assigned playback ID, or an empty optional when absent
 * @param diagnostic explanation supplied for the outcome, or an empty string when absent
 */
public record CommandResult(
        String requestId,
        Optional<PlaybackInstanceId> assignedInstanceId,
        String diagnostic
) {

    /**
     * Stores the request outcome and normalizes absent ID or diagnostic values.
     *
     * @param requestId non-null identity of the command request
     * @param assignedInstanceId optional assigned ID; null becomes an empty optional
     * @param diagnostic outcome explanation; null becomes an empty string
     * @throws NullPointerException if the request ID is null
     */
    public CommandResult {
        Objects.requireNonNull(requestId, "requestId");
        assignedInstanceId = assignedInstanceId == null ? Optional.empty() : assignedInstanceId;
        diagnostic = diagnostic == null ? "" : diagnostic;
    }
}

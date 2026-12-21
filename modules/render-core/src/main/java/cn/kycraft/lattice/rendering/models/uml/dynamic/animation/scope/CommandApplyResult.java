package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Optional;

/**
 * Successful application of one playback command, with the ID it assigned, if any.
 *
 * <p>An outcome reported by an open stage is provisional. Use the batch result to determine
 * whether the stage committed.
 *
 * @param assignedInstanceId newly assigned playback ID, or an empty optional for acceptance
 *        without an assignment
 */
public record CommandApplyResult(Optional<PlaybackInstanceId> assignedInstanceId) {

    /**
     * Records acceptance with an optional instance ID.
     *
     * @param assignedInstanceId assigned ID, with null treated the same as an empty optional
     */
    public CommandApplyResult {
        assignedInstanceId = assignedInstanceId == null ? Optional.empty() : assignedInstanceId;
    }

    /**
     * Reports success without assigning an instance ID.
     *
     * @return an accepted result with an empty ID
     */
    public static CommandApplyResult accepted() {
        return new CommandApplyResult(Optional.empty());
    }

    /**
     * Reports success with the ID allocated by a playback-creation command.
     *
     * @param id non-null ID already assigned to the playback
     * @return an accepted result containing that ID
     * @throws NullPointerException if the ID is null
     */
    public static CommandApplyResult created(PlaybackInstanceId id) {
        return new CommandApplyResult(Optional.of(id));
    }
}

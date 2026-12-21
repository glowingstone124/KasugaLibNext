package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Reports an expected rejection while applying one playback command.
 *
 * <p>Throw during {@link PlaybackCommandApplier.Stage#apply(PlaybackCommand)} when an invalid
 * request or an unavailable playback prevents one command from being applied. The transaction
 * records that command in {@link CommandCommit#rejected()} and continues with the remaining
 * envelopes. Use the message to explain the rejection to the caller.
 */
public final class CommandRejectedException extends RuntimeException {

    /**
     * Creates a rejection with a detail message for the command result.
     *
     * @param message rejection explanation; a null message becomes an empty
     *        {@link CommandResult#diagnostic() diagnostic} in the recorded result
     */
    public CommandRejectedException(String message) {
        super(message);
    }
}

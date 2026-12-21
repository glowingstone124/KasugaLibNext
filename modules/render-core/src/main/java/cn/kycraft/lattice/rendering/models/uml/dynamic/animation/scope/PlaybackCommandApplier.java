package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Applies commands that change playback instances, directly or in a logical step's command batch.
 *
 * <p>A {@link CommandRejectedException} from a stage's apply method describes an expected
 * rejection of one command. The command transaction records it and continues. Other runtime
 * failures during staged application abort the batch and request discard.
 */
@FunctionalInterface
public interface PlaybackCommandApplier {

    /**
     * Applies one command using this applier's direct path.
     *
     * @param command non-null playback command to apply
     * @return a non-null successful outcome, including any newly assigned playback ID
     * @throws CommandRejectedException if the command is rejected
     */
    CommandApplyResult apply(PlaybackCommand command);

    /**
     * Opens a command stage for one logical step.
     *
     * <p>The default stage forwards each command immediately to {@link #apply(PlaybackCommand)}
     * and uses no-op commit and discard hooks. Override for handlers that need rollback, either
     * by holding writes until commit or by saving and restoring a checkpoint as
     * {@link ScopedPlaybackCommandApplier} does for the playback registry.
     *
     * @return a non-null stage for the upcoming batch
     */
    default Stage begin() {
        return new Stage() {
            @Override
            public CommandApplyResult apply(PlaybackCommand command) {
                return PlaybackCommandApplier.this.apply(command);
            }

            @Override
            public void commit() {
            }

            @Override
            public void discard() {
            }
        };
    }

    /**
     * Handles one batch of playback commands, followed by commit or discard.
     *
     * <p>Process commands while the stage is open. The stage can hold writes until commit or
     * apply them immediately with a checkpoint for discard.
     */
    interface Stage {

        /**
         * Applies one command in this stage. Keep the stage usable after an expected command
         * rejection so the transaction can continue with the remaining commands.
         *
         * @param command non-null playback command to apply
         * @return a non-null outcome for the accepted command
         * @throws CommandRejectedException if the command is rejected
         */
        CommandApplyResult apply(PlaybackCommand command);

        /** Finalizes the stage, publishing deferred writes or keeping the changes already applied. */
        void commit();

        /**
         * Ends an aborted stage. For rollback-capable stages, drops deferred writes or restores
         * the saved state. The default stage from {@link PlaybackCommandApplier#begin()} has
         * no discard action.
         */
        void discard();
    }
}

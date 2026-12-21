package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Hooks for adapter-owned changes made by one controller during a logical step.
 *
 * <p>Return a checkpoint from {@link RuntimeController#beginStep()} to capture state before
 * evaluation. Implement hooks that complete normally so the whole controller round can be
 * finalized in order.
 */
@FunctionalInterface
public interface ControllerCheckpoint {

    /** Default checkpoint with no side effects on either commit or rollback. */
    ControllerCheckpoint NONE = () -> {
    };

    /** Restores captured adapter state when evaluation fails or the controller step is discarded. */
    void rollback();

    /**
     * Finalizes adapter changes before this controller's next binding state is installed.
     * The default hook leaves adapter state unchanged.
     */
    default void commit() {
    }
}

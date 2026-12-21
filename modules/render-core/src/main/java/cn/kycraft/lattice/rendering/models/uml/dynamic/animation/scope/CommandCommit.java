package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;

/**
 * Outcomes grouped by how a playback-command submission handled its envelopes.
 *
 * <p>A committed batch can contain individual rejections and skipped envelopes. A stage abort
 * reported by {@link CommandTransaction} carries the failure instead of per-command outcomes
 * from the aborted batch.
 *
 * @param applied newly accepted command outcomes
 * @param rejected expected per-command rejections
 * @param duplicates recorded outcomes reused for repeated request IDs in this batch or history
 * @param idempotentReuses number of envelopes that reused a recorded outcome
 * @param discarded envelopes skipped without an outcome reuse, for example superseded scalar
 *        proposals or repeated IDs whose earlier occurrence produced no recorded outcome
 * @param aborted whether the batch stopped with a stage failure
 * @param failure recorded runtime cause, or null when none is supplied
 */
public record CommandCommit(
        List<CommandResult> applied,
        List<CommandResult> rejected,
        List<CommandResult> duplicates,
        int idempotentReuses,
        List<CommandResult> discarded,
        boolean aborted,
        RuntimeException failure
) {

    /**
     * Copies the outcome lists into unmodifiable snapshots in the supplied order.
     *
     * @param applied non-null list of non-null accepted outcomes
     * @param rejected non-null list of non-null rejected outcomes
     * @param duplicates non-null list of non-null reused outcomes
     * @param idempotentReuses reported count of outcome reuses
     * @param discarded non-null list of non-null skipped outcomes
     * @param aborted whether the batch aborted
     * @param failure recorded runtime cause, which may be null
     * @throws NullPointerException if a list or an element is null
     */
    public CommandCommit {
        applied = List.copyOf(applied);
        rejected = List.copyOf(rejected);
        duplicates = List.copyOf(duplicates);
        discarded = List.copyOf(discarded);
    }

    /**
     * Reports an aborted batch with no per-command outcomes or recorded reuse.
     *
     * @param failure recorded runtime cause, or null when no cause is supplied
     * @return an aborted result with empty outcome lists
     */
    public static CommandCommit aborted(RuntimeException failure) {
        return new CommandCommit(List.of(), List.of(), List.of(), 0, List.of(), true, failure);
    }
}

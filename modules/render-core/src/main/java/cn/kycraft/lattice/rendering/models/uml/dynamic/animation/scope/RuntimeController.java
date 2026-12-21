package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Computes one controller frame from the pre-step inputs and previously installed state.
 *
 * <p>Keep input state read-only and return a replacement state for the binding to install on
 * commit. Use {@link #beginStep()} to checkpoint adapter state that evaluation updates in place.
 *
 * @param <S> controller state type, or {@link Void} when the controller stores no state in its binding
 */
@FunctionalInterface
public interface RuntimeController<S> {

    /**
     * Proposes the next state, playback commands, and control events for a logical step.
     *
     * <p>The managed scope applies command proposals through its command stage and commits the
     * returned state when the step succeeds. An individual rejected command can leave the overall
     * step successful. The scope dispatches control events after target publication.
     *
     * @param request non-null step context with the current binding state and pre-step observations
     * @return the non-null proposed frame
     */
    ControlFrame<S> evaluate(ControlEvaluationRequest<S> request);

    /**
     * Creates a controller for a scope that needs no control output.
     *
     * @return a controller that proposes null state and empty command and event lists
     */
    static RuntimeController<Void> none() {
        return request -> new ControlFrame<>(null, java.util.List.of(), java.util.List.of());
    }

    /**
     * Supplies the starting state to {@link ControllerBinding#create(RuntimeController)}.
     *
     * @return the initial state reference, or null by default
     */
    default S initialState() {
        return null;
    }

    /**
     * Captures a checkpoint before evaluating a controller step.
     *
     * <p>Capture adapter-owned state here so rollback can restore it after an evaluation failure
     * or a discarded round. On commit, the checkpoint's commit hook runs before the binding
     * installs the frame's next state.
     *
     * @return a non-null checkpoint, or {@link ControllerCheckpoint#NONE} by default
     */
    default ControllerCheckpoint beginStep() {
        return ControllerCheckpoint.NONE;
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Pairs one controller with the state supplied to it on each logical step.
 *
 * <p>The controller reads the last installed state and proposes a replacement in its frame.
 * The binding installs that replacement when the staged controller step commits.
 *
 * @param <S> controller state type, or {@link Void} for a controller without binding-owned state
 */
public final class ControllerBinding<S> implements ControllerRoute {

    private final RuntimeController<S> controller;
    private S state;

    private ControllerBinding(RuntimeController<S> controller, S state) {
        this.controller = Objects.requireNonNull(controller, "controller");
        this.state = state;
    }

    /**
     * Creates a binding by calling the controller's initial-state hook once.
     *
     * @param <S> controller state type
     * @param controller non-null controller to register
     * @return a binding initialized with {@link RuntimeController#initialState()}, which may be null
     */
    public static <S> ControllerBinding<S> create(RuntimeController<S> controller) {
        Objects.requireNonNull(controller, "controller");
        return new ControllerBinding<>(controller, controller.initialState());
    }

    /**
     * Creates a binding with caller-supplied state instead of invoking the initial-state hook.
     *
     * @param <S> controller state type
     * @param controller non-null controller to register
     * @param initialState starting state reference, which may be null
     * @return a binding initialized with that reference
     */
    public static <S> ControllerBinding<S> create(RuntimeController<S> controller, S initialState) {
        return new ControllerBinding<>(controller, initialState);
    }

    /**
     * Reads the state installed by initialization or the most recent committed controller step.
     *
     * @return the installed state reference, which may be null
     */
    public S state() {
        return state;
    }

    /**
     * Captures the controller's checkpoint, then evaluates a frame using the stored state and
     * shared pre-step context. The returned step defers state installation until commit.
     *
     * <p>If evaluation throws a runtime exception, the binding invokes the checkpoint's rollback
     * hook and rethrows the original exception, with any runtime failure from rollback suppressed.
     *
     * @param context non-null logical step, input snapshot, and playback observations
     * @return the frame and hooks staged for the coordinator's commit or discard
     */
    @Override
    public ControllerStep evaluate(ControllerEvaluationContext context) {
        ControllerCheckpoint checkpoint = controller.beginStep();
        try {
            ControlFrame<S> frame = controller.evaluate(new ControlEvaluationRequest<>(
                    context.timeStep(), context.inputs(), state,
                    context.activePlaybacks(), context.playbackEvents(), context.playbackTimes()));
            return new ControllerStep(frame, () -> commit(frame.nextState()), checkpoint);
        } catch (RuntimeException failure) {
            try {
                checkpoint.rollback();
            } catch (RuntimeException rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }

    private void commit(S nextState) {
        state = nextState;
    }
}

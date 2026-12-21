package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds the controller proposals and checkpoint hooks for one logical step.
 *
 * <p>The host applies command proposals and dispatches control events separately. A managed
 * scope commits the round after its playback-command transaction commits and routes target output before
 * dispatching events. After a successful commit or discard, subsequent finalization calls
 * have no effect.
 */
public final class ControllerRound {

    private final List<ControllerStep> steps;
    private boolean committed;
    private boolean discarded;

    ControllerRound(List<ControllerStep> steps) {
        this.steps = List.copyOf(steps);
    }

    /**
     * Collects the command proposals in controller registration order and each frame's list order.
     * The playback command stage consumes these proposals using its own application rules.
     *
     * @return unmodifiable list of proposed commands
     */
    public List<PlaybackCommand> commands() {
        if (steps.isEmpty()) return List.of();
        if (steps.size() == 1) return steps.getFirst().commands();
        List<PlaybackCommand> commands = new ArrayList<>();
        for (ControllerStep step : steps) {
            commands.addAll(step.commands());
        }
        return List.copyOf(commands);
    }

    /**
     * Collects the control events in controller registration order and each frame's list order.
     *
     * @return unmodifiable list of proposed control events for committed-step dispatch
     */
    public List<ControlEvent> events() {
        if (steps.isEmpty()) return List.of();
        if (steps.size() == 1) return steps.getFirst().events();
        List<ControlEvent> events = new ArrayList<>();
        for (ControllerStep step : steps) {
            events.addAll(step.events());
        }
        return List.copyOf(events);
    }

    /**
     * Commits a pending round in controller registration order. Each controller's checkpoint
     * commit hook runs before the corresponding binding installs its next state.
     *
     * @throws RuntimeException if a commit hook fails; earlier controllers may already be committed
     */
    public void commit() {
        if (committed || discarded) {
            return;
        }
        steps.forEach(ControllerStep::commit);
        committed = true;
    }

    /**
     * Discards a pending round by invoking checkpoint rollback hooks in reverse controller
     * order, without installing its proposed binding states.
     *
     * @throws RuntimeException if a rollback hook fails; remaining hooks are not invoked by that call
     */
    public void discard() {
        if (committed || discarded) {
            return;
        }
        for (int index = steps.size() - 1; index >= 0; index--) {
            steps.get(index).discard();
        }
        discarded = true;
    }
}

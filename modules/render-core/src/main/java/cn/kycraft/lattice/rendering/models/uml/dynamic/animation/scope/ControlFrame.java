package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;

/**
 * Proposed state, playback commands, and control events from one controller evaluation.
 *
 * <p>The binding installs the state reference at commit. The commands and events are ordered
 * snapshots of the controller's proposals for scope processing.
 *
 * @param <S> controller state type
 * @param nextState replacement state for the binding, which may be null
 * @param commands playback command proposals for the logical command stage
 * @param events control events for dispatch after publication of the committed step
 */
public record ControlFrame<S>(
        S nextState,
        List<PlaybackCommand> commands,
        List<ControlEvent> events
) {

    /**
     * Copies both lists into unmodifiable snapshots while retaining the state reference.
     *
     * @param nextState replacement state reference, which may be null
     * @param commands non-null command list with non-null elements
     * @param events non-null event list with non-null elements
     * @throws NullPointerException if either list or any element in it is null
     */
    public ControlFrame {
        commands = List.copyOf(commands);
        events = List.copyOf(events);
    }
}

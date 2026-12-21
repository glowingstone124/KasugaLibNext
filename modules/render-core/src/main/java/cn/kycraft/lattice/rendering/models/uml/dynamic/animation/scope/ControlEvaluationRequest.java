package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;
import java.util.Objects;

/**
 * Read-only observations and the current state reference supplied to one controller evaluation.
 *
 * <p>The managed scope resolves the planned interval using the playback graph before the current
 * step's commands are applied. Its {@code activePlaybacks} list contains all registered views,
 * including waiting, paused, and completed entries. Use {@link PlaybackView#active()} to select
 * entries eligible for sampling.
 *
 * @param <S> controller state type
 * @param timeStep planned root time transition, cause, and discontinuity
 * @param inputs values and pending triggers captured for this logical step
 * @param state state reference from the controller binding, which may be null
 * @param activePlaybacks supplied playback views, in snapshot order for a managed scope
 * @param playbackEvents timeline events observed for the interval, empty on a managed scope seek
 * @param playbackTimes detailed parent and source time resolutions in playback view order for a
 *        managed scope, or an empty list when omitted
 */
public record ControlEvaluationRequest<S>(
        TemporalStep timeStep,
        ScopeInputSnapshot inputs,
        S state,
        List<PlaybackView> activePlaybacks,
        List<PlaybackEvent> playbackEvents,
        List<PlaybackTimeResolution> playbackTimes
) {

    /**
     * Creates a request with playback views and events but no detailed time resolutions.
     *
     * @param timeStep non-null logical step
     * @param inputs non-null input snapshot
     * @param state current state reference, which may be null
     * @param activePlaybacks non-null list of non-null playback views
     * @param playbackEvents non-null list of non-null timeline events
     * @throws NullPointerException if the step, snapshot, a list, or a list element is null
     */
    public ControlEvaluationRequest(
            TemporalStep timeStep,
            ScopeInputSnapshot inputs,
            S state,
            List<PlaybackView> activePlaybacks,
            List<PlaybackEvent> playbackEvents
    ) {
        this(timeStep, inputs, state, activePlaybacks, playbackEvents, List.of());
    }

    /**
     * Takes unmodifiable snapshots of the three lists in the supplied order. The request
     * retains the provided input snapshot, controller state and list element references.
     *
     * @param timeStep non-null logical step
     * @param inputs non-null input snapshot
     * @param state current state reference, which may be null
     * @param activePlaybacks non-null list of non-null playback views
     * @param playbackEvents non-null list of non-null timeline events
     * @param playbackTimes non-null list of non-null local-time resolutions
     * @throws NullPointerException if the step, snapshot, a list, or a list element is null
     */
    public ControlEvaluationRequest {
        Objects.requireNonNull(timeStep, "timeStep");
        Objects.requireNonNull(inputs, "inputs");
        activePlaybacks = List.copyOf(Objects.requireNonNull(activePlaybacks, "activePlaybacks"));
        playbackEvents = List.copyOf(Objects.requireNonNull(playbackEvents, "playbackEvents"));
        playbackTimes = List.copyOf(Objects.requireNonNull(playbackTimes, "playbackTimes"));
    }
}

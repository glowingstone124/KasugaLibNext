package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;
import java.util.Objects;

/**
 * Shared observations from which each controller binding builds its own
 * {@link ControlEvaluationRequest}.
 *
 * <p>A managed scope freezes inputs once and resolves the planned step's two endpoints on
 * the registered playback graph before applying any commands from that step. The supplied
 * {@code activePlaybacks} views include every registered playback; check
 * {@link PlaybackView#active()} to identify entries eligible for sampling.
 *
 * @param timeStep planned root time transition, cause, and discontinuity
 * @param inputs values and pending triggers captured once for the round
 * @param activePlaybacks supplied playback views, including waiting, paused, and completed
 *        entries when produced by a managed scope
 * @param playbackEvents timeline events observed for that interval, empty on a managed scope seek
 * @param playbackTimes parent and source time resolutions in the same order as managed playback
 *        views, or an empty list when omitted
 */
public record ControllerEvaluationContext(
        TemporalStep timeStep,
        ScopeInputSnapshot inputs,
        List<PlaybackView> activePlaybacks,
        List<PlaybackEvent> playbackEvents,
        List<PlaybackTimeResolution> playbackTimes
) {

    /**
     * Creates a shared context with playback views and events and an empty resolution list.
     *
     * @param timeStep non-null logical step
     * @param inputs non-null input snapshot
     * @param activePlaybacks non-null list of non-null playback views
     * @param playbackEvents non-null list of non-null timeline events
     * @throws NullPointerException if the step, snapshot, a list, or a list element is null
     */
    public ControllerEvaluationContext(
            TemporalStep timeStep,
            ScopeInputSnapshot inputs,
            List<PlaybackView> activePlaybacks,
            List<PlaybackEvent> playbackEvents
    ) {
        this(timeStep, inputs, activePlaybacks, playbackEvents, List.of());
    }

    /**
     * Takes unmodifiable snapshots of the three lists in the supplied order, retaining the
     * input snapshot and each list element by reference.
     *
     * @param timeStep non-null logical step
     * @param inputs non-null input snapshot
     * @param activePlaybacks non-null list of non-null playback views
     * @param playbackEvents non-null list of non-null timeline events
     * @param playbackTimes non-null list of non-null local-time resolutions
     * @throws NullPointerException if the step, snapshot, a list, or a list element is null
     */
    public ControllerEvaluationContext {
        Objects.requireNonNull(timeStep, "timeStep");
        Objects.requireNonNull(inputs, "inputs");
        activePlaybacks = List.copyOf(activePlaybacks);
        playbackEvents = List.copyOf(playbackEvents);
        playbackTimes = List.copyOf(playbackTimes);
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;
import java.util.Objects;

/**
 * Logical data supplied to a target evaluator for one committed scope revision.
 *
 * <p>A managed scope resolves playback again after applying this step's commands and
 * committing controller state. Targets receive these post-command playback views and the
 * same frozen inputs and triggers used by the controllers for the step. Target evaluation
 * precedes dispatch of that step's control events. Frame interpolation and frame-only
 * inputs arrive separately through {@link RenderSampleContext}.
 *
 * @param revision non-negative revision of the published scope snapshot
 * @param timeStep committed logical transition and its discontinuity
 * @param rootTimeline committed root timeline state for the step
 * @param inputs values and triggers frozen for this step
 * @param activePlaybacks registered playback views in a managed scope, including inactive
 *        entries; use {@link PlaybackView#active()} to select sampleable entries
 * @param playbackTimes post-command time resolutions in managed playback view order,
 *        or an empty list when omitted
 */
public record TargetEvaluationContext(
        long revision,
        TemporalStep timeStep,
        RootTimelineSnapshot rootTimeline,
        ScopeInputSnapshot inputs,
        List<PlaybackView> activePlaybacks,
        List<PlaybackTimeResolution> playbackTimes
) {

    /**
     * Creates a context with an empty playback-time resolution list.
     *
     * @param revision non-negative revision of the published scope snapshot
     * @param timeStep logical transition that was evaluated
     * @param rootTimeline root timeline state after the step
     * @param inputs inputs and triggers captured for the step
     * @param activePlaybacks playback views, copied in list order
     * @throws IllegalArgumentException if the revision is negative
     * @throws NullPointerException if any reference argument or playback view is null
     */
    public TargetEvaluationContext(
            long revision,
            TemporalStep timeStep,
            RootTimelineSnapshot rootTimeline,
            ScopeInputSnapshot inputs,
            List<PlaybackView> activePlaybacks
    ) {
        this(revision, timeStep, rootTimeline, inputs, activePlaybacks, List.of());
    }

    /**
     * Takes unmodifiable snapshots of the two playback lists in their supplied order.
     * The logical step, root timeline, input snapshot and list elements are retained by reference.
     *
     * @param revision non-negative scope revision
     * @param timeStep non-null committed logical transition
     * @param rootTimeline non-null root timeline snapshot
     * @param inputs non-null frozen input snapshot for the step
     * @param activePlaybacks non-null list of non-null playback views
     * @param playbackTimes non-null list of non-null playback time resolutions
     * @throws IllegalArgumentException if the revision is negative
     * @throws NullPointerException if any reference argument or list element is null
     */
    public TargetEvaluationContext {
        if (revision < 0) {
            throw new IllegalArgumentException("revision must be non-negative");
        }
        Objects.requireNonNull(timeStep, "timeStep");
        Objects.requireNonNull(rootTimeline, "rootTimeline");
        Objects.requireNonNull(inputs, "inputs");
        activePlaybacks = List.copyOf(Objects.requireNonNull(activePlaybacks, "activePlaybacks"));
        playbackTimes = List.copyOf(Objects.requireNonNull(playbackTimes, "playbackTimes"));
    }
}

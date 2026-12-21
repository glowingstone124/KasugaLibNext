package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Finds timeline event occurrences in resolved playback intervals for the caller to handle.
 */
public final class TimeEventScanner {

    private static final double EPSILON = 1.0e-9;

    /**
     * Scans an active playback's advancing, unwrapped source interval. Inactive playbacks,
     * non-advancing intervals and {@link EventScanPolicy#SKIP} yield an empty list.
     *
     * <p>The scan includes the lower endpoint and excludes the upper endpoint, subject to a
     * floating-point tolerance. It clamps the lower endpoint to at least the source start and,
     * for {@link PlaybackBoundaryPolicy#STOP STOP} and {@link PlaybackBoundaryPolicy#HOLD_LAST HOLD_LAST},
     * caps the upper endpoint at the source end. Definitions are eligible inside the source
     * window; the exact source end is excluded.
     *
     * <p>Both repeating and ping-pong playback count an occurrence at the same offset in each
     * unwrapped source-duration interval. The scanner uses one-based occurrence numbers and
     * keeps the offset unchanged when ping-pong rendering switches direction.
     *
     * <p>Results sort by occurrence time, then event ID, then sequence. Repeated event IDs use
     * the first matching definition's offset as their sorting key.
     *
     * @param resolution non-null playback identity, activity and resolved time endpoints
     * @param binding non-null source window and boundary policy for that playback
     * @param definitions non-null list of non-null event definitions for the playback
     * @param policy non-null choice to scan or skip this interval
     * @return the ordered, unmodifiable list of observed occurrences
     * @throws NullPointerException if an argument or a scanned definition is null
     */
    public List<PlaybackEvent> scan(
            PlaybackTimeResolution resolution,
            PlaybackBinding binding,
            List<TimelineEventDefinition> definitions,
            EventScanPolicy policy
    ) {
        Objects.requireNonNull(resolution, "resolution");
        Objects.requireNonNull(binding, "binding");
        Objects.requireNonNull(definitions, "definitions");
        Objects.requireNonNull(policy, "policy");
        if (!resolution.active() || policy == EventScanPolicy.SKIP) {
            return List.of();
        }

        double lower = Math.max(binding.sourceStart(), resolution.previousUnwrappedSourceTime());
        double upper = switch (binding.boundaryPolicy()) {
            case STOP, HOLD_LAST ->
                    Math.min(binding.sourceEnd(), resolution.currentUnwrappedSourceTime());
            case REPEAT, PING_PONG -> resolution.currentUnwrappedSourceTime();
        };
        if (upper <= lower + EPSILON) {
            return List.of();
        }

        List<PlaybackEvent> events = new ArrayList<>();
        for (TimelineEventDefinition definition : definitions) {
            double sourceTime = binding.sourceStart() + definition.sourceOffsetSeconds();
            if (sourceTime < binding.sourceStart() - EPSILON
                    || sourceTime >= binding.sourceEnd() - EPSILON) {
                continue;
            }
            long first = firstOccurrence(sourceTime, binding.sourceDuration(), lower);
            double occurrenceTime = sourceTime + first * binding.sourceDuration();
            while (occurrenceTime < upper - EPSILON) {
                events.add(new PlaybackEvent(
                        resolution.instanceId(),
                        definition.eventId(),
                        Math.addExact(first, 1L)));
                first++;
                occurrenceTime = sourceTime + first * binding.sourceDuration();
            }
        }
        events.sort(Comparator.<PlaybackEvent>
                        comparingDouble(event -> occurrenceTime(event, definitions, binding))
                .thenComparing(PlaybackEvent::eventId)
                .thenComparingLong(PlaybackEvent::occurrenceSequence));
        return List.copyOf(events);
    }

    private static long firstOccurrence(double eventTime, double period, double lower) {
        if (lower <= eventTime) {
            return 0L;
        }
        return (long) Math.ceil((lower - eventTime) / period - EPSILON);
    }

    private static double occurrenceTime(
            PlaybackEvent event,
            List<TimelineEventDefinition> definitions,
            PlaybackBinding binding
    ) {
        double offset = definitions.stream()
                .filter(definition -> definition.eventId().equals(event.eventId()))
                .findFirst()
                .orElseThrow()
                .sourceOffsetSeconds();
        return binding.sourceStart() + offset
                + (event.occurrenceSequence() - 1L) * binding.sourceDuration();
    }
}

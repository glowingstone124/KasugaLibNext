package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;
import java.util.Objects;

/**
 * Allocates increasing revisions and builds immutable snapshots for one animation scope.
 *
 * <p>The managed scope uses the publisher after committing logical state, then routes the
 * resulting revision to its targets. Use the publisher from the scope's serialized step flow.
 */
public final class ScopeSnapshotPublisher implements AutoCloseable {

    private long revision;
    private boolean closed;

    /**
     * Reads the latest allocated revision, including after the publisher is closed.
     *
     * @return the last allocated revision, or zero before any allocation
     */
    public long currentRevision() {
        return revision;
    }

    /**
     * Allocates the next positive revision and constructs a snapshot from the committed state.
     *
     * <p>The snapshot retains the supplied step, timeline, and input references and copies the
     * playback list in order. Revision allocation precedes copying the playback list, so a null
     * element discovered during that copy consumes a revision.
     *
     * @param timeStep non-null logical step represented by the publication
     * @param rootTimeline non-null committed root clock state
     * @param inputs non-null logical input snapshot for the step
     * @param playbacks non-null list of non-null post-step playback resolutions
     * @return immutable snapshot with its newly allocated revision
     * @throws NullPointerException if a reference argument or playback list element is null
     * @throws IllegalStateException if the publisher is closed or the revision counter is exhausted
     */
    public ScopeSnapshot publish(
            TemporalStep timeStep,
            RootTimelineSnapshot rootTimeline,
            ScopeInputSnapshot inputs,
            List<PlaybackTimeResolution> playbacks
    ) {
        Objects.requireNonNull(timeStep, "timeStep");
        Objects.requireNonNull(rootTimeline, "rootTimeline");
        Objects.requireNonNull(inputs, "inputs");
        Objects.requireNonNull(playbacks, "playbacks");
        if (closed) {
            throw new IllegalStateException("scope snapshot publisher is closed");
        }
        if (revision == Long.MAX_VALUE) {
            throw new IllegalStateException("animation revision exhausted");
        }
        return new ScopeSnapshot(++revision, timeStep, rootTimeline, inputs, playbacks);
    }

    /**
     * Stops allocating revisions. The final allocated number and existing snapshots remain
     * readable. Repeated calls leave the publisher closed.
     */
    @Override
    public void close() {
        closed = true;
    }
}

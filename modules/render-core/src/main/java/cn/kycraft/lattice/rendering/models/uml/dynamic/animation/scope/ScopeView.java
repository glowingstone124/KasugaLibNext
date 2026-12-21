package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;
import java.util.UUID;

/**
 * Read-only snapshot of the clock, lifecycle and registered playbacks of an animation scope.
 *
 * <p>A managed scope resolves its registered playbacks at the current root time. Direct
 * {@link PlaybackControlPort} changes can appear in a new view before another logical revision
 * is published. Read the view through {@link AnimationScope#view()}, including after close.
 *
 * @param scopeId identity of the scope
 * @param previousTime previous root timeline endpoint in seconds
 * @param currentTime current root timeline time in seconds
 * @param revision latest published logical revision, or zero before a managed scope first publishes
 * @param paused whether the root clock is paused, independent of individual playback pause states
 * @param closed whether the scope has entered its closed state
 * @param activePlaybacks all registered playback views in a managed scope, including inactive entries
 */
public record ScopeView(
        UUID scopeId,
        double previousTime,
        double currentTime,
        long revision,
        boolean paused,
        boolean closed,
        List<PlaybackView> activePlaybacks
) {

    /**
     * Captures an unmodifiable snapshot of the playback view list in its supplied order.
     *
     * @param scopeId identity of the scope
     * @param previousTime previous root endpoint in seconds
     * @param currentTime current root time in seconds
     * @param revision logical publication revision
     * @param paused root clock pause flag
     * @param closed scope closure flag
     * @param activePlaybacks non-null list of non-null playback views to copy
     * @throws NullPointerException if the playback list or a view is null
     */
    public ScopeView {
        activePlaybacks = List.copyOf(activePlaybacks);
    }

    /**
     * Returns the same unmodifiable list as {@link #activePlaybacks()}.
     *
     * @return the registered playback views, including waiting, paused and completed instances;
     *         use {@link PlaybackView#active()} to select sampleable entries
     */
    public List<PlaybackView> playbackViews() {
        return activePlaybacks;
    }
}

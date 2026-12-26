package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Creates a command applier after a Scope has constructed its playback control port.
 *
 * <p>Proxy compositions expose this factory instead of a pre-bound applier so reusable
 * implementations can mutate the owning Scope's playback graph.
 */
@FunctionalInterface
public interface PlaybackCommandApplierFactory {

    /**
     * Binds a command handler to one scope. When configured, a {@link ManagedAnimationScope}
     * calls this factory during construction, before it registers the builder's targets and
     * playback roots.
     *
     * @param playbackPort the new scope's own playback control port
     * @return the non-null applier to use for playback commands in that scope
     */
    PlaybackCommandApplier create(PlaybackControlPort playbackPort);
}

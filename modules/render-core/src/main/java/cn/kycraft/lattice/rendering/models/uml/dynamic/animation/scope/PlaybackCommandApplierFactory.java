package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Binds a command applier to the playback control port of its owning animation scope.
 *
 * <p>Register it with
 * {@link ManagedAnimationScope.Builder#commandApplierFactory(PlaybackCommandApplierFactory)}.
 * A managed scope calls the factory with its own port during construction, before the builder's
 * initial root playbacks are registered.
 */
@FunctionalInterface
public interface PlaybackCommandApplierFactory {

    /**
     * Creates a handler targeting the supplied scope.
     *
     * @param playbackPort non-null port to use for this scope's playback operations
     * @return a non-null applier bound to that port
     */
    PlaybackCommandApplier create(PlaybackControlPort playbackPort);
}

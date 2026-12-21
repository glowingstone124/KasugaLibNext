package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * One runtime endpoint of an animation scope.
 *
 * <p>A target consumes immutable output for one stable address and writes its own slot. Logical
 * time, animation source resolution, and evaluation are handled by the owning scope.
 *
 * @param <O> immutable, target-specific output type
 */
public interface AnimationTarget<O> extends AutoCloseable {

    /**
     * Identifies the slot this endpoint owns within its scope.
     *
     * @return stable, non-null address used to register and publish to this endpoint
     */
    AnimationTargetRef ref();

    /**
     * Receives an active output or clear state for a committed logical revision.
     *
     * <p>In a {@link TargetRegistry}, a successful return lets the registry record the state as
     * the endpoint's accepted publication and use it in the next completed render batch.
     *
     * @param publication logical result addressed to this endpoint
     */
    void publish(TargetPublication<O> publication);

    /**
     * Samples a locally held publication for a caller that supplies only render inputs.
     *
     * <p>The default leaves the slot unchanged. The {@link TargetRegistry} supplies the selected
     * publication explicitly through {@link #sample(TargetPublication, RenderSampleContext)}.
     *
     * @param context frame token, interpolation fraction and frame-only inputs
     */
    default void sample(RenderSampleContext context) {
    }

    /**
     * Samples this endpoint's selected publication into its slot for one frame.
     *
     * <p>Use the supplied result as the source for interpolation or clearing while the owning
     * scope manages logical time and commands. A render pass uses one completed batch even if
     * publication progresses concurrently. This endpoint may receive an earlier revision
     * than other endpoints when a more recent publication failed.
     *
     * @param publication accepted result for this endpoint from the captured batch
     * @param context frame token, interpolation fraction and frame-only inputs
     */
    void sample(TargetPublication<O> publication, RenderSampleContext context);

    /**
     * Releases this endpoint's runtime references. Implementations make repeated calls safe;
     * the default is suitable for endpoints without owned references.
     */
    @Override
    default void close() {
    }
}

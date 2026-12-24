package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * One runtime endpoint of an animation scope.
 *
 * <p>A target consumes immutable output for one stable address. It does not advance logical time,
 * resolve animation sources, evaluate other targets, or write another target's slot.
 *
 * @param <O> immutable, target-specific output type
 */
public interface AnimationTarget<O> extends AutoCloseable {

    /**
     * Identifies the slot this endpoint owns within its scope. A {@link TargetRegistry}
     * uses the channel and address together to register the endpoint and route its publications.
     *
     * @return stable, non-null reference for this endpoint
     */
    AnimationTargetRef ref();

    /**
     * Receives the output state for one committed logical revision. A {@link TargetRegistry}
     * records the publication for sampling after this call returns successfully.
     *
     * @param publication active output or clear state addressed to this endpoint
     */
    void publish(TargetPublication<O> publication);

    /**
     * Samples a locally held publication into this target's slot for one render frame.
     * The default leaves the slot unchanged.
     *
     * <p>The model-level render entry point owns invocation order. Sampling must not advance
     * logical time or submit playback commands. A {@link TargetRegistry} invokes
     * {@link #sample(TargetPublication, RenderSampleContext)} with the selected publication.
     *
     * @param context frame token, interpolation fraction and frame-only inputs
     */
    default void sample(RenderSampleContext context) {
    }

    /**
     * Writes this target from one completed publication batch.
     *
     * <p>A render pass uses one completed batch even if a newer logical step is being evaluated.
     * If a target's latest evaluation or publication failed, its entry can retain an earlier
     * revision than another target's. Use the supplied publication for interpolation or clearing.
     *
     * @param publication this target's accepted result from the captured batch
     * @param context frame token, interpolation fraction and frame-only inputs
     */
    void sample(TargetPublication<O> publication, RenderSampleContext context);

    /** Detaches or releases this target's runtime references. Must be idempotent. */
    @Override
    default void close() {
    }
}

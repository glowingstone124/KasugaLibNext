package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

/**
 * Owns the logical clock, playback state, and publication revisions for one animation scope.
 *
 * <p>The host supplies elapsed time and stages inputs. Use this scope for logical advance and
 * lifecycle, and use an {@link AnimationRenderPort} to sample published target output separately.
 */
public interface AnimationScope extends AutoCloseable {

    /**
     * Submits elapsed host time using the scope's fixed-step and catch-up policy.
     *
     * <p>A call may publish several steps, or accumulate elapsed time until the next full step.
     * While paused it publishes no time steps and ignores the supplied elapsed time. If a later
     * step aborts, the result still includes earlier steps committed by this call.
     *
     * @param advance non-null elapsed host time and its cause
     * @return the published steps and revision range, the catch-up drop count, and the cause of any abort
     * @throws IllegalStateException if the scope is closed or the call reenters a logical advance
     */
    ScopeAdvanceResult advance(ScopeAdvance advance);

    /**
     * Exposes the writer that stages host values and one-shot triggers for logical steps.
     * Values persist across steps; triggers are consumed when the step that observes them commits.
     *
     * @return the input writer for this scope
     */
    AnimationInputPort inputPort();

    /**
     * Exposes lookup and control of registered playback instances while the scope is open.
     * Target publication happens separately when a scope step commits.
     *
     * @return the playback control port for this scope
     */
    PlaybackControlPort playbackPort();

    /**
     * Reads scope state without advancing it. Playback metadata is resolved at the current
     * root time and includes registered instances that are waiting, paused, or completed.
     *
     * @return an immutable view of time, revision, lifecycle flags and playback metadata,
     *         readable after close
     */
    ScopeView view();

    /**
     * Pauses the root clock by publishing a zero-delta control step. An already paused scope
     * keeps its revision, and time advances submitted during pause do not accumulate.
     *
     * @return the control-step result, or a result with no steps if already paused
     * @throws IllegalStateException if the scope is closed or the call reenters a logical advance
     */
    ScopeAdvanceResult pause();

    /**
     * Resumes the root clock by publishing a zero-delta control step. An already running scope
     * keeps its revision; subsequent advances supply fresh elapsed time.
     *
     * @return the control-step result, or a result with no steps if already running
     * @throws IllegalStateException if the scope is closed or the call reenters a logical advance
     */
    ScopeAdvanceResult resume();

    /**
     * Moves the root clock through a seek discontinuity, preserving the pause state and clearing
     * accumulated host time. The step skips timeline events crossed by the seek.
     *
     * @param scopeTime finite, non-negative destination on the root timeline in seconds
     * @return the seek-step result
     * @throws IllegalArgumentException if the destination is negative or not finite
     * @throws IllegalStateException if the scope is closed or the call reenters a logical advance
     */
    ScopeAdvanceResult seek(double scopeTime);

    /**
     * Reports the current root clock's pause state independently of each playback.
     *
     * @return {@code true} while the root clock is paused; closing clears this flag
     */
    boolean isPaused();

    /**
     * Reports whether the scope has been permanently closed.
     *
     * @return {@code true} after close
     */
    boolean isClosed();

    /**
     * Ends logical advancement and releases the scope's target endpoints. Repeated calls have no
     * effect, and {@link #view()} still reports the final time and revision.
     *
     * @throws IllegalStateException if a target fails to close with a runtime exception
     */
    @Override
    void close();
}

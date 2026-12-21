package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Holds the scope, render target, and evaluator for a scoped playback adapter.
 *
 * <p>Installation and detachment update the three references together. Each accessor reads
 * the attachment for that call; coordinate multiple reads through the owning adapter when
 * they must observe the same attachment.
 *
 * @param <A> target endpoint type used by this playback
 * @param <E> evaluator type used by this playback
 */
public final class ScopedPlaybackSession<A extends AnimationTarget<?>, E> {

    private final AtomicReference<Attachment<A, E>> attachment = new AtomicReference<>();

    /**
     * Installs the supplied scope, target, and evaluator together as the current attachment.
     * When replacing an attachment, the caller manages the lifetime of its previous scope.
     *
     * @param nextScope non-null scope for this playback
     * @param nextTarget non-null target to associate with the scope
     * @param nextEvaluator non-null evaluator to associate with the scope
     * @throws NullPointerException if any argument is null
     */
    public void attach(ManagedAnimationScope nextScope, A nextTarget, E nextEvaluator) {
        attachment.set(new Attachment<>(nextScope, nextTarget, nextEvaluator));
    }

    /**
     * Reads the scope from the current attachment.
     *
     * @return the attached scope, or {@code null} when detached
     */
    public ManagedAnimationScope scope() {
        Attachment<A, E> current = attachment.get();
        return current == null ? null : current.scope();
    }

    /**
     * Reads the target from the current attachment.
     *
     * @return the associated target, or {@code null} when detached
     */
    public A target() {
        Attachment<A, E> current = attachment.get();
        return current == null ? null : current.target();
    }

    /**
     * Reads the evaluator from the current attachment.
     *
     * @return the associated evaluator, or {@code null} when detached
     */
    public E evaluator() {
        Attachment<A, E> current = attachment.get();
        return current == null ? null : current.evaluator();
    }

    /**
     * Detaches the current scope, target, and evaluator, leaving the scope's lifetime to the
     * caller. Use {@link #closeScope()} to detach and close in one operation.
     */
    public void clear() {
        attachment.set(null);
    }

    /**
     * Detaches the current attachment and then closes its scope, if present. The scope
     * releases its registered endpoints.
     *
     * <p>A new attachment installed after detachment is retained. If closing the scope fails,
     * the former attachment stays detached and the failure propagates to the caller.
     *
     * @throws RuntimeException if closing the detached scope fails
     */
    public void closeScope() {
        Attachment<A, E> current = attachment.getAndSet(null);
        ScopedPlaybackSupport.close(current == null ? null : current.scope());
    }

    private record Attachment<A extends AnimationTarget<?>, E>(
            ManagedAnimationScope scope,
            A target,
            E evaluator
    ) {
        private Attachment {
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(evaluator, "evaluator");
        }
    }
}

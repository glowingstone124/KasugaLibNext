package cn.kycraft.lattice.rendering.models.uml.framework.schedule;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;

/**
 * Render-thread cache for sharing a sample across views or material passes with the very same
 * frame-token object. Both instance keys and frame tokens use identity rather than equality.
 * @param <I> type of instance sampled by the renderer
 */
public final class FrameSampleCache<I> {
    private final Set<I> sampled = Collections.newSetFromMap(new IdentityHashMap<>());
    private Object token;

    /**
     * Selects the frame-token object. A different object clears all previous samples, while
     * reusing the same object preserves them.
     * @param frameToken shared identity for the set of views or passes
     * @throws NullPointerException when the token is null
     */
    public void beginFrame(Object frameToken) {
        Objects.requireNonNull(frameToken, "frameToken");
        if (token != frameToken) { sampled.clear(); token = frameToken; }
    }

    /**
     * Marks the given instance as sampled and reports whether this is its first mark for the
     * current token.
     * @param instance non-null identity to mark
     * @return true on first insertion, false for an already sampled identity
     * @throws NullPointerException when the instance is null
     */
    public boolean firstSample(I instance) { return sampled.add(Objects.requireNonNull(instance, "instance")); }
    /**
     * Checks the current sample set without changing it.
     * @param instance instance identity to look up
     * @return true when the instance has already been marked
     */
    public boolean hasSampled(I instance) { return sampled.contains(instance); }
    /**
     * Removes one identity from the current token's sample set, allowing its next mark to be first.
     * @param instance identity to forget
     */
    public void forget(I instance) { sampled.remove(instance); }
    /**
     * Drops the current token and all sampled identities.
     */
    public void clear() { sampled.clear(); token = null; }
}

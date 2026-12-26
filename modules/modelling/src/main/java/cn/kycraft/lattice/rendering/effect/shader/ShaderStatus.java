package cn.kycraft.lattice.rendering.effect.shader;

import org.jetbrains.annotations.Nullable;

import java.util.Optional;

/**
 * Immutable public state of one exact shader handle.
 *
 * @param state shader lifecycle state
 * @param origin source or cache origin
 * @param queuePosition position observed in the preparation queue
 * @param queueWaitNanos time spent waiting in the queue
 * @param generation shader generation number
 * @param preparationNanos source preparation time
 * @param translationCacheHit whether translation used a cache hit
 * @param compileNanos compilation time
 * @param error failure message, or {@code null}
 */
public record ShaderStatus(
        ShaderLoadState state,
        ShaderLoadOrigin origin,
        int queuePosition,
        long queueWaitNanos,
        long generation,
        long preparationNanos,
        boolean translationCacheHit,
        long compileNanos,
        @Nullable String error
) {
    public Optional<String> failure() {
        return Optional.ofNullable(error);
    }
}

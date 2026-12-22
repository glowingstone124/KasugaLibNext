package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import org.jetbrains.annotations.Nullable;

/** Resolves a named playback definition to its current immutable time binding. */
@FunctionalInterface
public interface PlaybackBindingProvider {

    /**
     * Looks up the current time binding for a playback definition.
     *
     * <p>The {@linkplain ScopedPlaybackCommandApplier#factory(PlaybackBindingProvider) standard
     * command applier} consults this provider when applying play and replace commands. An
     * unavailable binding is reported as a rejected command.
     *
     * @param definitionId playback definition identifier supplied by the command
     * @return the definition's immutable time binding, or {@code null} when unavailable
     */
    @Nullable
    PlaybackBinding binding(String definitionId);
}

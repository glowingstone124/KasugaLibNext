package cn.kycraft.lattice.rendering.effect.post.graph;

import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Identifies a render target for declaring graph pass reads and writes.
 * @param kind whether to use the current view's main target or a graph-managed target
 * @param id logical descriptor ID for managed targets; {@code null} for the main target
 */
public record PostProcessGraphTarget(Kind kind, @Nullable ResourceLocation id) {
    private static final PostProcessGraphTarget MAIN = new PostProcessGraphTarget(Kind.MAIN, null);

    /**
     * Creates a logical target with the identifier appropriate to its kind.
     * @param kind target kind
     * @param id logical ID for a managed target, or {@code null} for the main target
     * @throws IllegalArgumentException if the target kind and presence of the ID disagree
     */
    public PostProcessGraphTarget {
        Objects.requireNonNull(kind, "kind");
        if (kind == Kind.MAIN && id != null) {
            throw new IllegalArgumentException("The main target does not have a managed target ID");
        }
        if (kind == Kind.MANAGED && id == null) {
            throw new IllegalArgumentException("A managed target requires an ID");
        }
    }

    /**
     * References the current view's main render target.
     * @return the shared main target reference
     */
    public static PostProcessGraphTarget main() {
        return MAIN;
    }

    /**
     * References a graph-managed render target by its logical descriptor ID.
     * @param id ID used when declaring the target in the graph
     * @return the managed target reference
     */
    public static PostProcessGraphTarget managed(ResourceLocation id) {
        return new PostProcessGraphTarget(Kind.MANAGED, Objects.requireNonNull(id, "id"));
    }

    /**
     * Identifies references to the active view's main target.
     * @return whether this is the main target reference
     */
    public boolean isMain() {
        return kind == Kind.MAIN;
    }

    @Override
    public String toString() {
        return isMain() ? "main" : Objects.requireNonNull(id).toString();
    }

    /**
     * Selects how a graph resolves the logical target.
     */
    public enum Kind {
        /**
         * The main render target for the active view.
         */
        MAIN,
        /**
         * A graph-managed target resolved from a registered descriptor.
         */
        MANAGED
    }
}

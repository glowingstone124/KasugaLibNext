package cn.kycraft.lattice.create.registration.bogey;

import net.minecraft.resources.ResourceLocation;

import java.util.Objects;

/**
 * Identifies the client renderer definition used for a size in a Create bogey style.
 * Handles compare by the full resource location: another handle with the same namespace
 * and path can look up the same renderer factory and visualizer.
 *
 * <p>Creating a handle does not register a definition or invoke its factory. The client
 * renderer registry holds keys weakly; keep the handle passed to registration reachable
 * while the mapping is needed. An equal handle can look up the mapping but does not keep
 * the registered key alive.
 *
 * @param id namespaced key for the renderer definition, independent of the style and size keys
 */
public record BogeyRendererHandle(ResourceLocation id) {
    /**
     * Creates a handle retaining the supplied key, without resolving a renderer.
     *
     * @param id the renderer definition's key
     * @throws NullPointerException if {@code id} is null
     */
    public BogeyRendererHandle {
        Objects.requireNonNull(id, "id");
    }

    /**
     * Creates a new handle for the supplied renderer key.
     *
     * @param id the renderer definition's key
     * @return a handle whose {@link #id()} is the supplied resource location
     * @throws NullPointerException if {@code id} is null
     */
    public static BogeyRendererHandle of(ResourceLocation id) {
        return new BogeyRendererHandle(id);
    }
}

package cn.kycraft.lattice.rendering.effect.shader;

import net.minecraft.client.renderer.ShaderInstance;

/** Complete shader lifecycle observer; callbacks run on the render thread. */
public interface ShaderLoadListener {
    /** A no-op listener for registrations that do not observe shader lifecycle changes. */
    ShaderLoadListener NONE = new ShaderLoadListener() {};

    /**
     * Observes a shader installed on this registration. A later reload can install a different
     * instance; the callback does not transfer ownership.
     *
     * @param shader the installed Minecraft shader instance
     * @param generation the handle generation captured for this installation
     */
    default void onReady(ShaderInstance shader, long generation) {}

    /**
     * Observes a reported load or preparation failure for this registration.
     *
     * @param error the registry’s description of the failure
     */
    default void onFailure(String error) {}

    /**
     * Observes invalidation of this registration or its previously installed shader, including
     * replacement or removal. The default implementation does nothing.
     */
    default void onInvalidated() {}
}

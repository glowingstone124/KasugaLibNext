package cn.kycraft.lattice.rendering.effect.shader;

import cn.kycraft.lattice.rendering.effect.RenderRegistration;

import java.util.concurrent.CompletableFuture;

/** Owned shader registration with exact preload and status controls. */
public interface ShaderRegistration extends RenderRegistration {
    /**
     * Returns the declaration captured by this registration.
     *
     * @return the shader descriptor
     */
    RenderShaderDescriptor descriptor();

    /**
     * Returns the stable handle associated with this registration. It does not follow another
     * registration that reuses the same shader ID.
     *
     * @return this registration’s handle
     */
    RenderShaderHandle handle();

    /**
     * Reads the state of this exact handle. A closed or replaced handle reports its own cached
     * status rather than the replacement’s state.
     *
     * @return the current or last published status of this registration
     */
    default ShaderStatus status() {
        return handle().status();
    }

    /**
     * Requests a late preload for this exact registration. Acceptance can mean waiting for
     * preparation or entering the compile queue; it does not mean a shader is ready.
     *
     * @return true if a new request was accepted, false if no request was scheduled
     */
    default boolean preload() {
        return handle().preload();
    }

    /**
     * Waits for this registration to become ready without itself requesting a preload. A failed,
     * closed or replaced registration completes the future exceptionally.
     *
     * @return a future for this registration’s ready status
     */
    default CompletableFuture<ShaderStatus> whenReady() {
        return handle().whenReady();
    }
}

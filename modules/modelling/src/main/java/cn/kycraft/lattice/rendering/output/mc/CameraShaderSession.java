package cn.kycraft.lattice.rendering.output.mc;

import java.io.IOException;

/** The optional shader pipeline owned by an independent world camera. */
public interface CameraShaderSession extends AutoCloseable {
    /**
     * Creates a scope that activates the camera shader session.
     *
     * @return shader session scope
     */
    Scope enter();

    /** Finishes the current camera shader frame. */
    void finish();

    @Override
    void close() throws IOException;

    /** Scope for one active camera shader frame. */
    interface Scope extends AutoCloseable {
        /** Begins a shader frame inside this scope. */
        void beginFrame();

        @Override
        void close();
    }
}

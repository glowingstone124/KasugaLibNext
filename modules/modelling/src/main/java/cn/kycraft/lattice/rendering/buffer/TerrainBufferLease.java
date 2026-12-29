package cn.kycraft.lattice.rendering.buffer;

import org.jetbrains.annotations.ApiStatus;

/**
 * Internal render-thread protocol for the last view of a discarded terrain grid.
 * A reader can keep the existing GL allocation alive, but does not keep the source
 * buffer open for uploads. The mesh may change until the grid is discarded.
 */
@ApiStatus.Internal
public interface TerrainBufferLease {
    /**
     * Acquires one read lease on the render thread. Release it exactly once if this returns true.
     */
    boolean lattice$retainMesh();
    /** Returns a read lease and releases a retired allocation after the last reader. */
    void lattice$releaseMesh();

    /** A mesh may reach the VAO before the section which owns its sort state is published. */
    boolean lattice$awaitingPublication();
    /** Marks the uploaded vertices as belonging to the published section's sort state. */
    void lattice$publishVertices();
}

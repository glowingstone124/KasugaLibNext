package cn.kycraft.lattice.rendering.models.uml.util;

import org.jetbrains.annotations.Nullable;

/**
 * Identifies the primitive layout of a model's mesh data. A mixed surface model can
 * contain triangles and quads; its nominal vertex count is not a description of every face.
 */
public enum MeshMode {

    /**
     * Line segments, with two vertices per primitive.
     */
    LINES(2),
    /**
     * Triangle faces, with three vertices per primitive.
     */
    TRIANGLES(3),
    /**
     * Quadrilateral faces, with four vertices per primitive.
     */
    QUADS(4),
    /**
     * Mixed surface layouts, using four as the nominal vertex count.
     */
    MIXED(4);

    /**
     * Nominal vertex count associated with this mode; four is shared by quads and mixed meshes.
     */
    public final int vertexCount;

    MeshMode(int vertexCount) {
        this.vertexCount = vertexCount;
    }

    /**
     * Finds the first declared mode with the requested nominal count. Four selects
     * {@link #QUADS}, not {@link #MIXED}; other unsupported counts have no match.
     *
     * @param vertexCount number of vertices in a primitive
     * @return the matching mode, or {@code null} if the count is unsupported
     */
    public static @Nullable MeshMode getByVertexCount(int vertexCount) {
        for (MeshMode m : values()) {
            if (m.vertexCount == vertexCount) {
                return m;
            }
        }
        return null;
    }
}

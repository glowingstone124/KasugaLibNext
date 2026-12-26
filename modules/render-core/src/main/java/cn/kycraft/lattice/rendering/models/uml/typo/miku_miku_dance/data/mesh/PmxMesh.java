package cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.mesh;

import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.mesh.ColorizedMeshData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.mesh.MeshData;
import lombok.Getter;
import lombok.Setter;
import org.joml.Vector4f;

/**
 * One PMX triangle, addressed by three zero-based indices into the original vertex
 * table. The indices keep their face order even when model assembly maps source
 * vertices to shared render vertices. The face also carries a mutable RGBA color.
 */
public class PmxMesh implements MeshData, ColorizedMeshData {

    @Getter
    private final Number vertex1, vertex2, vertex3;

    @Getter
    @Setter
    private Vector4f meshColor;

    /**
     * Keeps the three source indices in their supplied order and creates an opaque
     * white RGBA color for this face.
     *
     * @param vertex1 first corner's source vertex index
     * @param vertex2 second corner's source vertex index
     * @param vertex3 third corner's source vertex index
     */
    public PmxMesh(Number vertex1, Number vertex2, Number vertex3) {
        this.vertex1 = vertex1;
        this.vertex2 = vertex2;
        this.vertex3 = vertex3;
        meshColor = new Vector4f(1, 1, 1, 1);
    }

    /**
     * Returns the current face color by reference. Mutating this vector changes the
     * face color; replacing the color with {@code setMeshColor} changes which vector is returned.
     *
     * @return live RGBA color, initially (1, 1, 1, 1)
     */
    @Override
    public Vector4f getColor() {
        return meshColor;
    }
}

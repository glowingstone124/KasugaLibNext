package cn.kycraft.lattice.rendering.models.uml.structure.basic;

import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.BoneBindingData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.vertex.VertexData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.HashMap;

/**
 * A source vertex with a position, per-mesh normals and UVs keyed by both mesh and
 * material. Positions, UVs and normals are mutable vectors. A model's reverse bone
 * index reads the vertex binding when the shared model is constructed.
 */
@Getter
public class Vertex {

    private final Vector3f position;

    private final HashMap<Mesh, HashMap<Material, Vector2f>> uvs;
    private final HashMap<Mesh, Vector3f> normals;

    @Nullable
    private final VertexData data;

    @Setter
    @NonNull
    private BoneBinding binding;

    /**
     * Position of this vertex inside its model's {@code Vertex[]} array, set by {@code MorphInstance}
     * construction. -1 until then. Backs the index-based morph result arrays (no per-vertex hashing).
     */
    @Setter
    private int index = -1;

    /**
     * Creates a vertex with empty UV and normal maps and no bone binding. Install a binding
     * before including this vertex in a shared model.
     *
     * @param position stored position vector
     * @param data optional format-specific vertex metadata
     */
    public Vertex(Vector3f position, @Nullable VertexData data) {
        this.position = position;
        this.uvs = new HashMap<>();
        this.normals = new HashMap<>();
        this.data = data;
    }

    /**
     * Creates a vertex from the supplied maps and binding, retaining all of them by reference.
     *
     * @param position stored position vector
     * @param uvs per-mesh map of material-specific UV coordinates
     * @param normals per-mesh surface normals
     * @param binding bone influences and deformation function
     * @param data optional format-specific vertex metadata
     */
    public Vertex(Vector3f position, HashMap<Mesh, HashMap<Material, Vector2f>> uvs, HashMap<Mesh, Vector3f> normals, BoneBinding binding, @Nullable VertexData data) {
        this.position = position;
        this.uvs = uvs;
        this.normals = normals;
        this.data = data;
        this.binding = binding;
    }

    /**
     * Creates a vertex with a new position and normal map, sharing the source's UV map,
     * format data and current binding. The model-local vertex index starts at {@code -1}
     * instead of being copied.
     *
     * @param vertex source of UV data, metadata and binding
     * @param position replacement position vector
     * @param normals replacement per-mesh normal map
     */
    public Vertex(Vertex vertex, Vector3f position, HashMap<Mesh, Vector3f> normals) {
        this.position = position;
        this.uvs = vertex.uvs;
        this.normals = normals;
        this.data = vertex.data;
        this.binding = vertex.binding;
    }

    /**
     * Stores or replaces a mesh/material UV and records the mesh's current normal vector
     * for this vertex. Later mutation of the supplied vectors remains visible through the mappings.
     *
     * @param mesh face owning the texture coordinates
     * @param material material selecting the UV on that face
     * @param uv texture-coordinate vector to retain
     */
    public void addUV(Mesh mesh, Material material, Vector2f uv) {
        uvs.computeIfAbsent(mesh, m -> new HashMap<>()).put(material, uv);
        normals.put(mesh, mesh.getNormal());
    }

    /**
     * Looks up the stored UV for this exact mesh/material association.
     *
     * @param mesh face owning the mapping
     * @param material material on the face
     * @return stored UV vector, or null if either level of the mapping is absent
     */
    @Nullable
    public Vector2f getUV(Mesh mesh, Material material) {
        HashMap<Material, Vector2f> meshUVs = uvs.get(mesh);
        if (meshUVs == null) {
            return null;
        }
        return meshUVs.get(material);
    }

    /**
     * Looks up the vertex normal for one face. An unmapped face receives a fresh zero
     * vector; this fallback is not inserted into the normal map.
     *
     * @param mesh face whose normal is requested
     * @return stored normal for the face, or a fresh zero vector for an absent mapping
     */
    public Vector3f getNormal(Mesh mesh) {
        return normals.getOrDefault(mesh, new Vector3f());
    }
}

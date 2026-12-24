package cn.kycraft.lattice.rendering.models.uml.structure.basic;

import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.BoneBindingData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.mesh.MeshData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.vertex.VertexData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * A model face with its boundary vertices, stored normal, local transform and assigned
 * materials. Visibility queries inspect bindings on the current vertices. The model's
 * render-mesh array is selected separately when the model is constructed.
 */
@Getter
public class Mesh {

    private final Vertex[] vertices;

    private final Vector3f normal;

    @Setter
    private boolean visible = true, culled = false;

    @Nullable
    private final MeshData data;

    @NonNull
    @Setter
    private Transform transform;

    @NonNull
    private Material[] materials;

    /**
     * Creates a face retaining the supplied arrays, transform and normal vector. It starts
     * visible and not culled.
     *
     * @param vertices face vertices in boundary order
     * @param normal mutable normal vector stored by this mesh
     * @param transform local face transform
     * @param materials materials assigned to the face
     * @param data optional format-specific mesh metadata
     * @throws NullPointerException if the transform or material array is null
     */
    public Mesh(Vertex[] vertices, Vector3f normal, @NonNull Transform transform, @NonNull Material[] materials, @Nullable MeshData data) {
        this.vertices = vertices;
        this.transform = transform;
        this.data = data;
        this.normal = normal;
        this.materials = materials;
    }

    /**
     * Checks face visibility with each contributing bone's hierarchy visibility.
     *
     * @return true when the face is enabled and its binding data permits rendering
     */
    public boolean isVisibleForRendering() {
        return isVisibleForRendering(Bone::isVisibleInHierarchy);
    }

    /**
     * Checks the mesh's visible flag, then inspects positive bone weights using the supplied
     * visibility predicate. An unbound vertex, any visible contributing bone, or a mesh with no
     * positive influences at all permits rendering. The separate culling flag is not consulted.
     *
     * @param boneVisible visibility lookup for bones with positive influence
     * @return true when the mesh should participate in rendering under this lookup
     */
    public boolean isVisibleForRendering(Predicate<Bone> boneVisible) {
        if (!visible) return false;
        boolean hasInfluence = false;
        for (Vertex vertex : vertices) {
            BoneBinding binding = vertex.getBinding();
            if (binding == null) return true;
            for (Pair<Bone, Float> weight : binding.getWeights()) {
                if (weight.getSecond() <= 0) continue;
                hasInfluence = true;
                if (boneVisible.test(weight.getFirst())) return true;
            }
        }
        return !hasInfluence;
    }

    /**
     * Writes the normalized sum of adjacent-edge cross products into the stored normal
     * vector. The current calculation wraps neighboring vertex indices by material count.
     * For a nondegenerate triangle with a single face material, supply its normal at
     * construction; the wrapped calculation can produce a non-finite vector for that layout.
     *
     * @throws ArithmeticException if the mesh has vertices and no materials
     * @throws IndexOutOfBoundsException if a wrapped neighbor index exceeds the vertex array
     */
    public void calculateNormal() {
        Vector3f p1 = new Vector3f(),
                 p2 = new Vector3f(),
                 p3 = new Vector3f();
        Vector3f normal = new Vector3f();
        for (int i = 0; i < vertices.length; i++) {
            int j1 = (i + 1) % materials.length;
            int j2 = (i + 2) % materials.length;
            p1.set(vertices[i].getPosition());
            p2.set(vertices[j1].getPosition());
            p3.set(vertices[j2].getPosition());
            normal.add(new Vector3f(p2).sub(p1).cross(p3.sub(p2)));
        }
        normal.normalize();
        this.normal.set(normal);
    }
}

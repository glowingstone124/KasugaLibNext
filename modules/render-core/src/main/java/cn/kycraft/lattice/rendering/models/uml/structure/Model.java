package cn.kycraft.lattice.rendering.models.uml.structure;

import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.Morph;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationLibrary;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.BoneBindingData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.mesh.MeshData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.vertex.VertexData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.AnchorData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.SkeletonData;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Shared model definition from which runtime instances are created. It retains the source
 * arrays and material/skeleton objects, snapshots the initially renderable meshes and builds
 * reverse indices from materials and bones to vertices. Build vertex bindings before
 * constructing the model so these indices describe the completed asset.
 */
@Getter
public class Model {

    private final Vertex[] vertices;

    private final Mesh[] meshes;

    private final Mesh[] renderMeshes;

    private final Bone[] bones;

    private final Skeleton skeleton;

    @Nullable
    private final ModelData modelData;

    private final MaterialSet materialSet;

    private final Map<Material, Set<Vertex>> vertexByMaterials;

    private final Map<Bone, Set<Vertex>> vertexByBones;

    private final Morph morph;

    private final MeshMode meshMode;
    private final AnimationLibrary animations = new AnimationLibrary();

    /**
     * Reports whether instances of this asset may create renderer resources. The base model
     * opts in; transform-only model types can override this independently of mesh count.
     *
     * @return true for a render-capable definition
     */
    public boolean isRenderable() {
        return true;
    }


    /**
     * Constructs the shared definition. Optional format data configures the skeleton first.
     * The model then selects the render meshes, initializes its morph registry and vertex
     * indices, and passes the completed definition to the format's model hook. Arrays and
     * their elements are retained rather than copied.
     *
     * @param vertices vertices with their bone bindings already installed
     * @param meshes all source meshes, including those excluded from rendering
     * @param bones source bones in the model's order
     * @param skeleton shared skeleton definition
     * @param materialSet material and texture definitions
     * @param meshMode primitive mode for rendering
     * @param modelData optional format-specific lifecycle hooks
     * @param morph shared morph definitions, or null to create a registry for this model
     */
    public Model(Vertex[] vertices,
                 Mesh[] meshes,
                 Bone[] bones,
                 Skeleton skeleton,
                 MaterialSet materialSet,
                 MeshMode meshMode,
                 @Nullable ModelData modelData,
                 @Nullable Morph morph) {
        this.vertices = vertices;
        this.meshes = meshes;
        this.bones = bones;
        this.skeleton = skeleton;
        this.modelData = modelData;
        if (modelData != null) modelData.configureSkeleton(skeleton);
        this.renderMeshes = Arrays.stream(meshes).filter(Mesh::isVisibleForRendering).toArray(Mesh[]::new);
        this.materialSet = materialSet;
        this.meshMode = meshMode;
        this.morph = morph == null ? new Morph(this) : morph;
        this.vertexByMaterials = new HashMap<>();
        this.vertexByBones = new HashMap<>();
        collectVertexByMaterials();
        collectVertexByBones();
        if (modelData != null) modelData.configureModel(this);
    }

    /**
     * Adds every vertex of every source mesh under each material listed by that mesh.
     * This constructor hook runs before the bone index is populated. Repeated contributions
     * collapse into the same set; invoking it again adds entries to the existing index.
     */
    protected void collectVertexByMaterials() {
        for (Mesh m : meshes) {
            for (Material mat : m.getMaterials()) {
                vertexByMaterials.computeIfAbsent(mat, material -> new HashSet<>());
                for (Vertex v : m.getVertices()) {
                    vertexByMaterials.get(mat).add(v);
                }
            }
        }
    }

    /**
     * Adds each source vertex under every bone listed in its binding, including zero-weight
     * entries. Called after material indexing and before the format's completed-model hook.
     * Reinvocation adds to the existing index.
     */
    protected void collectVertexByBones() {
        for (Vertex v : vertices) {
            BoneBinding binding = v.getBinding();
            for (Pair<Bone, Float> weight : binding.getWeights()) {
                Bone bone = weight.getFirst();
                vertexByBones.computeIfAbsent(bone, b -> new HashSet<>()).add(v);
            }
        }
    }

    /**
     * Looks up vertices indexed from all meshes that declare the supplied material.
     *
     * @param m material used by one or more source meshes
     * @return the stored, mutable vertex set for a known key, or an immutable empty set for an unknown key
     */
    public Set<Vertex> getVertexByMaterial(Material m) {
        return vertexByMaterials.getOrDefault(m, Set.of());
    }

    /**
     * Looks up vertices whose binding lists the bone, independently of effective weight and
     * mesh visibility.
     *
     * @param b bone referenced by vertex bindings
     * @return the stored, mutable vertex set for a known key, or an immutable empty set for an unknown key
     */
    public Set<Vertex> getVertexByBone(Bone b) {
        return vertexByBones.getOrDefault(b, Set.of());
    }
}

package cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj;

import cn.kycraft.lattice.rendering.models.uml.loaders.serial.ContextData;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import lombok.Setter;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.*;

/**
 * Faces and per-object or per-group state for a Wavefront OBJ load. Each face
 * remembers the material active when it was added. Geometry assembly resolves
 * its corner indices against the loader's file-wide position, UV and normal tables,
 * not this context's attribute lists.
 */
public class ObjContextData implements ContextData<ObjContextData> {

    @Getter
    private final String name;

    @Getter
    private final ArrayList<Vector3f> vertexPositions, vertexNormals;

    @Getter
    private final ArrayList<Vector2f> vertexUvs;

    @Getter
    private final ArrayList<ArrayList<ObjVertexBinding>> bindings;

    @Getter
    private final ArrayList<String> bindingMaterials;

    @Getter
    private String mtlName;

    @Getter
    @Setter
    private boolean smoothShading;

    @Getter
    private final boolean isGroup;

    /**
     * Creates an empty object or group with no active material and smoothing disabled.
     *
     * @param name OBJ object or group name
     * @param isGroup true for a group context, false for an object context
     */
    public ObjContextData(String name, boolean isGroup) {
        this.name = name;
        vertexPositions = new ArrayList<>();
        vertexNormals = new ArrayList<>();
        vertexUvs = new ArrayList<>();
        this.bindings = new ArrayList<>();
        this.bindingMaterials = new ArrayList<>();
        mtlName = null;
        smoothShading = false;
        this.isGroup = isGroup;
    }

    /**
     * Appends the vector itself to this context's local position list.
     *
     * @param vertex position to retain
     */
    public void v(Vector3f vertex) {
        vertexPositions.add(vertex);
    }

    /**
     * Appends the vector itself to this context's local normal list.
     *
     * @param normal normal to retain
     */
    public void vn(Vector3f normal) {
        vertexNormals.add(normal);
    }

    /**
     * Sets the material name captured by subsequent faces. Faces already added keep
     * their recorded name.
     *
     * @param mtlName active material name, or {@code null} for no named material
     */
    public void useMtl(String mtlName) {
        this.mtlName = mtlName;
    }

    /**
     * Appends the vector itself to this context's local texture-coordinate list.
     *
     * @param uv texture coordinates to retain
     */
    public void vt(Vector2f uv) {
        vertexUvs.add(uv);
    }

    /**
     * Sets the stored OBJ smoothing flag. Setting the flag does not recalculate normals.
     *
     * @param smooth whether smoothing is marked active for this context
     */
    public void s(boolean smooth) {
        this.smoothShading = smooth;
    }

    /**
     * Appends one face in corner order, retaining the supplied list together with the
     * current material name. Indices are already resolved against the loader's tables.
     *
     * @param vertexBindings ordered corner bindings, with at least two entries
     * @throws IllegalArgumentException if fewer than two bindings are supplied
     */
    public void f(ArrayList<ObjVertexBinding> vertexBindings) {
        if (vertexBindings.size() < 2) {
            throw new IllegalArgumentException("Face must have at least 2 vertices");
        }
        bindings.add(vertexBindings);
        bindingMaterials.add(mtlName);
    }

    /**
     * Completes the serial frame without creating geometry. To append its faces and
     * vertices, use {@link #buildVertexAndMesh} with the object's bone.
     *
     * @param context serial context completing the frame
     */
    @Override
    public void build(SerialContext<ObjContextData> context) {
    }

    /**
     * Appends geometry for this context to the loader. Faces retain their corner
     * count and recorded material, and share one vertex per referenced position
     * index within this build. Usable authored normals are normalized; other
     * corners use the face normal. Each emitted vertex has full weight on the
     * supplied bone.
     *
     * @param loader loader holding the file-wide attribute tables and receiving the geometry
     * @param bone bone to which this context's emitted vertices are bound
     */
    public void buildVertexAndMesh(ObjModelLoader<?, ?, ?> loader, Bone bone) {
        String boneName = bone.getName();
        ArrayList<Pair<ObjVertexBinding, Pair<Integer, Integer>>>[] verticesAndMeshes = new ArrayList[loader.getObjVertexPositions().size()];
        Mesh[] meshes = new Mesh[bindings.size()];
        for (int i = 0; i < bindings.size(); i++) {
            ArrayList<ObjVertexBinding> faces = bindings.get(i);
            if (!hasValidVertexIndices(faces, verticesAndMeshes.length)) {
                continue;
            }
            String materialName = bindingMaterials.get(i);
            Vector3f faceNormal = calculateFaceNormal(faces, loader.getObjVertexPositions());
            meshes[i] = new Mesh(new Vertex[faces.size()], faceNormal, new Transform(),
                    new Material[]{loader.getMaterial(this, loader, materialName)},
                    loader.getMeshData(this, loader));
            int j = 0;
            for (ObjVertexBinding binding : faces) {
                int vIndex = binding.vertexIndex();
                ArrayList<Pair<ObjVertexBinding, Pair<Integer, Integer>>> m = verticesAndMeshes[vIndex];
                if (m == null) {
                    m = new ArrayList<>();
                    verticesAndMeshes[vIndex] = m;
                }
                m.add(Pair.of(binding, Pair.of(i, j)));
                j++;
            }
        }
        List<Vertex> vertices = new ArrayList<>();
        for (ArrayList<Pair<ObjVertexBinding, Pair<Integer, Integer>>> b : verticesAndMeshes) {
            if (b == null || b.isEmpty()) continue;
            Vector3f position = null;
            int i = 0;
            Vertex vertex = null;
            for (Pair<ObjVertexBinding, Pair<Integer, Integer>> pair : b) {
                ObjVertexBinding binding = pair.getFirst();
                Pair<Integer, Integer> p = pair.getSecond();
                Mesh mesh = meshes[p.getFirst()];
                if (position == null) {
                    position = loader.getObjVertexPositions().get(binding.vertexIndex());
                    vertex = new Vertex(
                            position, loader.getVertexData(this, loader, boneName)
                    );
                }
                mesh.getVertices()[p.getSecond()] = vertex;
                vertex.getNormals().put(mesh, mesh.getNormal());
                if (binding.textureIndex() >= 0 && binding.textureIndex() < loader.getObjVertexUvs().size()) {
                    vertex.addUV(mesh, mesh.getMaterials()[0], loader.getObjVertexUvs().get(binding.textureIndex()));
                }
                if (binding.normalIndex() >= 0 && binding.normalIndex() < loader.getObjVertexNormals().size()) {
                    Vector3f normal = loader.getObjVertexNormals().get(binding.normalIndex());
                    if (isUsableNormal(normal)) {
                        vertex.getNormals().put(mesh, new Vector3f(normal).normalize());
                    }
                }
            }
            vertex.setBinding(new BoneBinding(new Pair[]{Pair.of(bone, 1.0f)}, BoneBindingFunc.BDEF, null));

            vertices.add(vertex);
        }
        loader.getVertices().addAll(vertices);
        loader.getMeshes().addAll(Arrays.stream(meshes).filter(Objects::nonNull).toList());
    }

    private boolean hasValidVertexIndices(ArrayList<ObjVertexBinding> faces, int vertexCount) {
        for (ObjVertexBinding binding : faces) {
            if (binding.vertexIndex() < 0 || binding.vertexIndex() >= vertexCount) {
                return false;
            }
        }
        return true;
    }

    private static Vector3f calculateFaceNormal(
            List<ObjVertexBinding> face,
            List<Vector3f> positions
    ) {
        Vector3f origin = positions.get(face.getFirst().vertexIndex());
        Vector3f normal = new Vector3f();
        for (int i = 1; i + 1 < face.size(); i++) {
            Vector3f a = positions.get(face.get(i).vertexIndex());
            Vector3f b = positions.get(face.get(i + 1).vertexIndex());
            normal.add(new Vector3f(a).sub(origin).cross(new Vector3f(b).sub(origin)));
        }
        if (isUsableNormal(normal)) {
            return normal.normalize();
        }
        return new Vector3f(0f, 1f, 0f);
    }

    private static boolean isUsableNormal(Vector3f normal) {
        return normal != null
                && Float.isFinite(normal.x())
                && Float.isFinite(normal.y())
                && Float.isFinite(normal.z())
                && normal.lengthSquared() > 1e-12f;
    }
}

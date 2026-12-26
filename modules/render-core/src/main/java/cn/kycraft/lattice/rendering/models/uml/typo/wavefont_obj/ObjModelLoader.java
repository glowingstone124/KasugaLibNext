package cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj;

import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.Morph;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.text_stream.TextStreamLoader;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.BoneBindingData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.mesh.MeshData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.vertex.VertexData;
import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.SkeletonData;
import cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.mtl.MtlLoader;
import cn.kycraft.lattice.rendering.models.uml.typo.wavefont_obj.processors.*;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Stack;

/**
 * Stateful Wavefront OBJ text loader that builds Lattice geometry from positions, UVs,
 * normals, face bindings and named materials. Subclasses adapt input and resource
 * identifiers, resolve material libraries and supply model metadata. The standard
 * model path retains polygon corners; a subclass can replace the build step with a
 * different output adapter.
 *
 * @param <InputType> source representation converted to OBJ text
 * @param <OutputIdentifier> key used for a constructed model
 * @param <TextureIdentifier> key used by the loader's material-set builder
 */
public abstract class ObjModelLoader<
        InputType, OutputIdentifier, TextureIdentifier> extends TextStreamLoader<InputType, OutputIdentifier, TextureIdentifier, ObjContextData> {

    @Setter
    @Getter
    private String mtllibURL;

    @Getter
    private final ArrayList<Vertex> vertices;

    @Getter
    private final ArrayList<Mesh> meshes;

    @Getter
    private final ArrayList<Vector3f> objVertexPositions;

    @Getter
    private final ArrayList<Vector2f> objVertexUvs;

    @Getter
    private final ArrayList<Vector3f> objVertexNormals;

    @Getter
    private final ArrayList<Bone> bones;

    @Getter
    private InputType currentInput;

    @Getter
    private final MtlLoader mtlLoader;

    /**
     * Creates a line-oriented parser with independent choices for built-in OBJ and MTL processors.
     *
     * @param name loader name
     * @param trim whether to trim OBJ lines and collapse repeated spaces before dispatch
     * @param useDefaultProcessors whether to install the standard OBJ directives
     * @param mtlUseDefaultProcessors whether to install the standard MTL directives
     */
    public ObjModelLoader(String name, boolean trim, boolean useDefaultProcessors, boolean mtlUseDefaultProcessors) {
        super(name, "\n", trim);
        mtllibURL = null;
        vertices = new ArrayList<>();
        meshes = new ArrayList<>();
        objVertexPositions = new ArrayList<>();
        objVertexUvs = new ArrayList<>();
        objVertexNormals = new ArrayList<>();
        bones = new ArrayList<>();
        mtlLoader = new MtlLoader(this, mtlUseDefaultProcessors);
        if (useDefaultProcessors) useDefaultProcessors();
    }

    /**
     * Registers the handlers for {@code v}, {@code vt}, {@code vn}, {@code o},
     * {@code g}, {@code usemtl}, {@code f}, {@code mtllib} and {@code s}. Existing
     * handlers under these keys are replaced.
     */
    public void useDefaultProcessors() {
        registerProcessor("v", new ObjVertexProcessor());
        registerProcessor("vt", new ObjUvProcessor());
        registerProcessor("o", new ObjObjectProcessor());
        registerProcessor("g", new ObjGroupProcessor());
        registerProcessor("vn", new ObjNormalProcessor());
        registerProcessor("usemtl", new ObjUseMtlProcessor());
        registerProcessor("f", new ObjBindingProcessor());
        registerProcessor("mtllib", new ObjMtlProcessor());
        registerProcessor("s", new ObjSmoothShadeProcessor());
    }

    /**
     * Records the current input, processes its OBJ text and returns the build result.
     * The standard builder obtains the actual map key from {@link #getIdentifier};
     * an adapter using the requested identifier must supply that association.
     *
     * @param identifier requested output identifier
     * @param input source for this load
     * @return the map populated by the build step
     */
    @Override
    public Map<OutputIdentifier, Model> load(OutputIdentifier identifier, InputType input) {
        currentInput = input;
        return super.load(identifier, input);
    }

    /**
     * Resolves and parses the pending material library, sending built entries to
     * {@link #consumeTexture}. The library token is cleared after parsing. With no
     * pending token or a null resolution, this call returns without parsing.
     */
    public void loadMtl() {
        if (mtllibURL == null) return;
        String mtlContent = getTextureContent(mtllibURL);
        if (mtlContent == null) return;
        mtlLoader.readMtlFile(mtlContent);
        mtllibURL = null;
    }

    /**
     * Supplies optional metadata when the standard OBJ context creates a vertex for a source position.
     *
     * @param data current OBJ object or group
     * @param loader OBJ loader requesting metadata
     * @param boneName name assigned to the output bone
     * @return vertex payload, or null to use the ordinary representation
     */
    public abstract @Nullable VertexData getVertexData(ObjContextData data, ObjModelLoader loader, String boneName);

    /**
     * Supplies optional metadata for a face mesh built from the current OBJ context.
     *
     * @param data current OBJ object or group
     * @param loader OBJ loader requesting metadata
     * @return mesh payload, or null to use the ordinary representation
     */
    public abstract @Nullable MeshData getMeshData(ObjContextData data, ObjModelLoader loader);

    /**
     * Resolves a texture by its MTL lookup key.
     *
     * @param data current OBJ object or group
     * @param loader requesting loader
     * @param mtlName texture lookup key
     * @return texture associated with the key
     */
    public abstract @NonNull Texture getTexture(ObjContextData data, ObjModelLoader loader, String mtlName);

    /**
     * Resolves the model material to assign to faces using the active MTL name.
     *
     * @param data current OBJ object or group
     * @param loader requesting loader
     * @param mtlName name selected by the face, which can be null before a material is selected
     * @return model material for the face
     */
    public abstract @NonNull Material getMaterial(ObjContextData data, ObjModelLoader loader, String mtlName);

    /**
     * Supplies optional metadata when the standard builder creates a group bone or a synthetic root.
     *
     * @param loader OBJ loader requesting metadata
     * @param boneName name assigned to the output bone
     * @return bone payload, or null for the default representation
     */
    public abstract @Nullable BoneData getBoneData(ObjModelLoader loader, String boneName);

    /**
     * Provides an extension point for optional per-vertex binding metadata. The default OBJ context creates its single-weight BDEF binding directly.
     *
     * @param loader OBJ loader requesting metadata
     * @param bone bone receiving the binding
     * @param vertex vertex being bound
     * @return binding payload requested by an adapter, or null
     */
    public abstract @Nullable BoneBindingData getBoneBindingData(ObjModelLoader loader, Bone bone, Vertex vertex);

    /**
     * Supplies optional skeleton metadata after the root and bone array have been assembled.
     *
     * @param loader OBJ loader requesting metadata
     * @param bones complete bone array, including any synthetic root
     * @return skeleton payload, or null
     */
    public abstract @Nullable SkeletonData getSkeletonData(ObjModelLoader loader, Bone[] bones);

    /**
     * Supplies optional metadata for the model created by the standard builder.
     *
     * @param loader OBJ loader requesting metadata
     * @return model payload, or null
     */
    public abstract @Nullable ModelData getModelData(ObjModelLoader loader);

    /**
     * Chooses the map key under which the standard builder publishes the finished model.
     *
     * @param loader requesting loader
     * @param input source originally passed to the load
     * @return output key for this input
     */
    public abstract @NonNull OutputIdentifier getIdentifier(ObjModelLoader loader, InputType input);

    /**
     * Supplies the anchors passed to the assembled skeleton. Return an empty array when no anchors are needed.
     *
     * @param loader requesting loader
     * @param bones complete bone array
     * @param rootBone selected root bone
     * @return anchor array for the skeleton
     */
    public abstract @NonNull Anchor[] getAnchors(ObjModelLoader loader, Bone[] bones, Bone rootBone);

    /**
     * Receives a material definition completed by the MTL parser for use by the OBJ adapter.
     *
     * @param texture parsed material values and texture-map references
     */
    public abstract void consumeTexture(ObjTextureData texture);

    /**
     * Resolves a material-library token to MTL source text for {@link #loadMtl}.
     *
     * @param mtlUrl library token selected by the OBJ source
     * @return the MTL text, or null to defer parsing
     */
    public abstract String getTextureContent(String mtlUrl);

    /**
     * Supplies an optional morph for the finished model. The standard build invokes this hook after consuming the pending OBJ groups.
     *
     * @param loader requesting loader
     * @param context parser context after standard group finalization
     * @return additional morph data, or null in the default implementation
     */
    public Morph collectMorph(ObjModelLoader loader, SerialContext<ObjContextData> context) {
        return null;
    }

    /**
     * Returns the top OBJ context, pushing an object named {@code default} when the stack is empty.
     *
     * @param context mutable parser stack
     * @return the active object or group
     */
    public ObjContextData ensureContext(SerialContext<ObjContextData> context) {
        if (context.isEmpty()) {
            context.push(new ObjContextData("default", false));
        }
        return context.peek();
    }

    /**
     * Converts an OBJ position index to a zero-based index in the current position table.
     * Positive values are one-based; a negative value counts back from the current table
     * size. Zero maps to -1. This conversion does not check table bounds.
     *
     * @param objIndex index written in the OBJ face
     * @return converted table index
     */
    public int resolveVertexIndex(int objIndex) {
        return resolveObjIndex(objIndex, objVertexPositions.size());
    }

    /**
     * Converts an OBJ texture-coordinate index to a zero-based index in the current texture-coordinate table.
     * Positive values are one-based; a negative value counts back from the current table
     * size. Zero maps to -1. This conversion does not check table bounds.
     *
     * @param objIndex index written in the OBJ face
     * @return converted table index
     */
    public int resolveUvIndex(int objIndex) {
        return resolveObjIndex(objIndex, objVertexUvs.size());
    }

    /**
     * Converts an OBJ normal index to a zero-based index in the current normal table.
     * Positive values are one-based; a negative value counts back from the current table
     * size. Zero maps to -1. This conversion does not check table bounds.
     *
     * @param objIndex index written in the OBJ face
     * @return converted table index
     */
    public int resolveNormalIndex(int objIndex) {
        return resolveObjIndex(objIndex, objVertexNormals.size());
    }

    private int resolveObjIndex(int objIndex, int size) {
        if (objIndex > 0) return objIndex - 1;
        if (objIndex < 0) return size + objIndex;
        return -1;
    }

    /**
     * Pops contexts through the nearest group marker and emits a bone containing meshes
     * for the popped object contexts in their original order. An ungrouped batch receives
     * a generated bone name. An empty stack produces no bone.
     *
     * @param context parser stack from which to consume the batch
     */
    public void endHighestGroup(SerialContext<ObjContextData> context) {
        if (context.isEmpty()) return;
        Stack<ObjContextData> tempStack = new Stack<>();
        ObjContextData cache;
        String boneName = null;
        while (!context.isEmpty()) {
            cache = context.pop();
            if (cache.isGroup()) {
                boneName = cache.getName();
                break;
            } else {
                tempStack.push(cache);
            }
        }
        if (boneName == null) boneName = "bone_" + tempStack.hashCode();
        Bone bone = new Bone(boneName, new Transform(), getBoneData(this, boneName));
        while (!tempStack.isEmpty()) {
            cache = tempStack.pop();
            cache.buildVertexAndMesh(this, bone);
        }
        this.bones.add(bone);
    }

    /**
     * Clears the current input, pending MTL token, accumulated geometry and OBJ index
     * tables. Processor registrations and the adapter's material-set builder are retained.
     */
    public void clear() {
        this.mtllibURL = null;
        this.currentInput = null;
        this.vertices.clear();
        this.meshes.clear();
        this.objVertexPositions.clear();
        this.objVertexUvs.clear();
        this.objVertexNormals.clear();
        this.bones.clear();
    }

    /**
     * Consumes remaining groups, then puts a model under the identifier selected for the
     * current input. A single bone becomes the root; multiple bones are parented under a
     * synthetic root, and an empty input gets a root of its own. The model retains face
     * meshes and uses {@link MeshMode#QUADS}. Per-load geometry is cleared after publication.
     *
     * @param result mutable destination map for the completed model
     */
    @Override
    public void build(HashMap<OutputIdentifier, Model> result) {
        while (!getContext().isEmpty()) {
            endHighestGroup(getContext());
        }
        Bone rootBone;
        if (bones.size() == 1) rootBone = bones.getFirst();
        else rootBone = new Bone("root", new Transform(), getBoneData(this, "root"));
        if (bones.size() > 1) {
            rootBone.setChildren(bones.toArray(new Bone[0]));
            bones.forEach(b -> b.setParent(rootBone));
        }
        Bone[] b = new Bone[bones.size() > 1 ? bones.size() + 1 : 1];
        if (bones.size() > 1) {
            b[0] = rootBone;
            for (int i = 0; i < bones.size(); i++) {
                b[i + 1] = bones.get(i);
            }
        } else {
            b[0] = rootBone;
        }
        Skeleton skeleton = new Skeleton(
                b, rootBone, getAnchors(this, b, rootBone), getSkeletonData(this, b), new Transform()
        );
        Model model = new Model(
                vertices.toArray(new Vertex[0]),
                meshes.toArray(new Mesh[0]),
                b,
                skeleton,
                materialSetBuilder().endMaterialSet(),
                MeshMode.QUADS,
                getModelData(this),
                collectMorph(this, getContext())
        );
        result.put(getIdentifier(this, currentInput), model);
        clear();
    }
}

package cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance;

import cn.kycraft.lattice.rendering.models.uml.loaders.MaterialSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.ContextData;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.byte_stream.ByteStreamLoader;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.byte_stream.StreamLoader;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.byte_stream.basic.BasicLoaders;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.byte_stream.basic.TextLoader;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.BlendMode;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.Morph;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.holder.GroupMorph;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.holder.MorphHolder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.types.BoneTransformMorph;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.types.MaterialColorMorph;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.types.MorphType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.types.VertexPosMorph;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.types.VertexUvMorph;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.MaterialSet;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Sprite;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.bone.BoneChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.bone.BoneSetChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.header.HeaderChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.header.HeaderInfoChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.material.MaterialChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.material.MaterialSetChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.mesh.MeshChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.mesh.MeshSetChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.texture.TextureSetChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.vertex.VertexChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.chunk.vertex.VertexSetChunk;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.bone.PmxBoneBinding;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.PmxTail;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.PmxTail.*;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.bone.*;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.header.PmxHeader;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.material.PmxMaterial;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.mesh.PmxMesh;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.vertex.PmxVertex;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * Reads one PMX 2.0 or 2.1 model from a little-endian buffer and converts its geometry,
 * materials, skeleton and supported morphs through backend hooks. The input adapter supplies
 * the buffer and manages any stream or archive used to obtain it. Chunk readers advance that
 * buffer's position; return a separate view to preserve the caller's position.
 *
 * <p>Run PMX loads sequentially, including across instances: the header reader is shared and
 * holds temporary decoding state. Each invocation has its own serial context, while the parsed
 * sections on the loader are replaced as the corresponding chunks are read.
 *
 * @param <InputType> format or container from which the adapter obtains the model buffer
 * @param <OutputIdentifier> key under which the converted model is published
 * @param <TextureIdentifier> backend key used to load and register a texture
 * @param <M> backend data type carried by the per-load serial context
 */
public abstract class PMXLoader<InputType, OutputIdentifier, TextureIdentifier, M extends ContextData<M>>
        extends ByteStreamLoader<InputType, OutputIdentifier, TextureIdentifier, M> {

    /**
     * Shared reader for the header's global settings, including the text encoding and index
     * widths in bytes. The header configures it with the current global-data length.
     */
    public static final HeaderInfoChunk HEADER_INFO_CHUNK = new HeaderInfoChunk();

    /**
     * Shared first stage of the PMX pipeline. It reads the signature, version, global settings
     * and localized model names and descriptions before the section readers are configured.
     */
    public static final HeaderChunk HEADER_CHUNK = new HeaderChunk(HEADER_INFO_CHUNK);

    private final MeshSetChunk meshSetChunk;

    private final VertexSetChunk vertexSetChunk;

    private final TextureSetChunk textureSetChunk;

    private final MaterialSetChunk materialSetChunk;

    private final TextLoader textLoader;

    private final BoneSetChunk boneSetChunk;
    private final PmxTailReader tailReader;

    @Getter
    private boolean textureLoading;

    @Getter
    private final String name;

    @Getter
    private PmxHeader header;

    @Getter
    private List<PmxVertex> vertices;

    @Getter
    private List<PmxMesh> meshes;

    @Getter
    private List<String> textures;

    @Getter
    private List<PmxMaterial> materials;

    @Getter
    private List<PmxBone> bones;

    @Getter
    private PmxTail tail;

    /**
     * Sets up the header, vertex, face, texture, material, bone and tail readers in file order.
     * The input is read later, when the adapter is asked to load a model.
     *
     * @param name loader name exposed to callers
     */
    public PMXLoader(String name) {
        this.name = name;
        this.textLoader = new TextLoader(StandardCharsets.UTF_8);
        registerLoader(HEADER_CHUNK);
        vertexSetChunk = new VertexSetChunk();
        registerLoader(vertexSetChunk);
        meshSetChunk = new MeshSetChunk();
        registerLoader(meshSetChunk);
        textureSetChunk = new TextureSetChunk();
        registerLoader(textureSetChunk);
        materialSetChunk = new MaterialSetChunk();
        registerLoader(materialSetChunk);
        boneSetChunk = new BoneSetChunk();
        registerLoader(boneSetChunk);
        tailReader = new PmxTailReader(this);
        registerLoader(tailReader);
        textureLoading = false;
    }

    /**
     * Retains each recognized section's parsed result. After reading the header, it configures
     * text decoding and installs readers for the subsequent sections.
     *
     * @param loader reader that just finished
     * @param buffer active input buffer positioned after that section
     * @param result object returned by the reader
     * @param context serial context for this load
     */
    @Override
    public void afterLoader(StreamLoader loader, ByteBuffer buffer, Object result, SerialContext<M> context) {
        if (loader == HEADER_CHUNK) {
            this.header = (PmxHeader) result;
            getTextLoader();
            vertexSetChunk.setVertexChunk(new VertexChunk(this));
            meshSetChunk.setMeshChunk(new MeshChunk(this));
            textureSetChunk.setTextLoader(textLoader);
            materialSetChunk.setMaterialChunk(new MaterialChunk(this));
            boneSetChunk.setBoneChunk(new BoneChunk(this));
        } else if (loader == vertexSetChunk) {
            this.vertices = (List<PmxVertex>) result;
        } else if (loader == meshSetChunk) {
            this.meshes = (List<PmxMesh>) result;
        } else if (loader == textureSetChunk) {
            this.textures = (List<String>) result;
        } else if (loader == materialSetChunk) {
            this.materials = (List<PmxMaterial>) result;
        } else if (loader == boneSetChunk) {
            this.bones = (List<PmxBone>) result;
        } else if (loader == tailReader) {
            this.tail = (PmxTail) result;
        }
    }

    /**
     * Publishes the assembled triangle model after all sections have been read. Equal source
     * vertices share a model vertex; the original face corners supply material-specific UVs
     * and normals. Bone conversion precedes binding and morph construction. Models with zero
     * or multiple root bones receive a synthetic root.
     *
     * @param map destination updated under the supplied key after assembly
     * @param outputIdentifier key for the converted model
     * @param buffer input buffer after the tail reader; assembly uses the retained sections
     * @param context serial context for this load
     * @throws IllegalStateException if the number of named materials differs from the source table
     * @throws PmxFormatException if face indices, material surface ranges or bone parent indices
     *         are inconsistent with the parsed tables
     */
    @Override
    public void build(Map<OutputIdentifier, Model> map, OutputIdentifier outputIdentifier, ByteBuffer buffer, SerialContext<M> context) {
        MaterialSetBuilder builder = materialSetBuilder();
        registerTextures(builder, textures);
        registerMaterials(builder, materials);
        Map<Object, Material> materialMap = Map.copyOf(builder.getMaterialByIds());
        MaterialSet materialSet = builder.endMaterialSet();

        if (materialMap.size() != materials.size()) {
            throw new IllegalStateException("Material count mismatch: expected " + materials.size() + ", got " + materialMap.size());
        }

        Map<PmxVertex, List<PmxVertex>> vertexMapping = new HashMap<>();
        Map<PmxVertex, Integer> vertexIndices = new HashMap<>();
        List<PmxVertex> sortedVertices = new ArrayList<>();
        int[] mappings = new int[vertices.size()];
        int i = 0;
        for (PmxVertex v : vertices) {
            Integer existingIndex = vertexIndices.get(v);
            if (existingIndex != null) {
                List<PmxVertex> duplicates = vertexMapping.get(v);
                duplicates.add(v);
                mappings[i] = existingIndex;
            } else {
                ArrayList<PmxVertex> duplicates = new ArrayList<>();
                duplicates.add(v);
                vertexMapping.put(v, duplicates);
                sortedVertices.add(v);
                int newIndex = sortedVertices.size() - 1;
                vertexIndices.put(v, newIndex);
                mappings[i] = newIndex;
            }
            i++;
        }

        int mappingSize = vertexMapping.size();
        Vertex[] verticesArray = new Vertex[mappingSize];
        for (i = 0; i < sortedVertices.size(); i++) {
            PmxVertex v = sortedVertices.get(i);
            List<PmxVertex> duplicates = vertexMapping.get(v);
            Vertex vertex = getVertex(v, duplicates);
            verticesArray[i] = vertex;
        }

        Mesh[] meshesArray = new Mesh[meshes.size()];
        for (i = 0; i < meshes.size(); i++) {
            PmxMesh m = meshes.get(i);
            int source1 = checkedVertexIndex(m.getVertex1().intValue(), mappings.length);
            int source2 = checkedVertexIndex(m.getVertex2().intValue(), mappings.length);
            int source3 = checkedVertexIndex(m.getVertex3().intValue(), mappings.length);
            Vertex v1 = verticesArray[mappings[source1]];
            Vertex v2 = verticesArray[mappings[source2]];
            Vertex v3 = verticesArray[mappings[source3]];
            Mesh mesh = getMesh(v1, v2, v3, m);
            meshesArray[i] = mesh;
        }

        int offset = 0;
        for (i = 0; i < materials.size(); i++) {
            PmxMaterial m = materials.get(i);
            int count = m.meshCount / 3;
            if (m.meshCount < 0 || m.meshCount % 3 != 0 || offset + count > meshes.size()) {
                throw new PmxFormatException("Invalid PMX material surface count at material " + i
                        + ": " + m.meshCount);
            }
            Material material = materialMap.get(m);
            for (int j = offset; j < offset + count; j++) {
                PmxMesh pMesh = meshes.get(j);
                Mesh mesh = meshesArray[j];
                mesh.getMaterials()[0] = material;
                int mesh1Val = pMesh.getVertex1().intValue();
                setUVAndNormalForVertex(
                        mappings[mesh1Val],
                        mesh1Val, material, verticesArray, mesh
                );
                int mesh2Val = pMesh.getVertex2().intValue();
                setUVAndNormalForVertex(
                        mappings[mesh2Val],
                        mesh2Val, material, verticesArray, mesh
                );
                int mesh3Val = pMesh.getVertex3().intValue();
                setUVAndNormalForVertex(
                        mappings[mesh3Val],
                        mesh3Val, material, verticesArray, mesh
                );
            }
            offset += count;
        }
        if (offset != meshes.size()) {
            throw new PmxFormatException("PMX materials cover " + (offset * 3)
                    + " surface indices, expected " + (meshes.size() * 3));
        }

        // PMX stores normals per source vertex, but equivalent vertices can be
        // duplicated at UV/material seams. Reconcile compatible triangle
        // corners before the backend flattens every face into its GPU buffer.
        PmxNormalSmoother.smooth(meshesArray);

        Bone[] boneArray = new Bone[bones.size()];
        Bone rootBone = null;
        List<Bone> childOfRoot = new ArrayList<>();
        boolean hasMultiRootBone = false;

        for (i = 0; i < bones.size(); i++) {
            PmxBone bone = bones.get(i);
            scaleBone(bone);
        }

        for (i = 0; i < bones.size(); i++) {
            PmxBone b = bones.get(i);
            Bone bone = getBone(bones, b);
            boneArray[i] = bone;
            if (b.parentBoneIndex.intValue() == -1) {
                if (rootBone == null) {
                    rootBone = bone;
                    continue;
                }
                if (hasMultiRootBone) {
                    childOfRoot.add(bone);
                    continue;
                }
                childOfRoot.add(rootBone);
                rootBone = createSyntheticRoot();
                childOfRoot.add(bone);
                hasMultiRootBone = true;
            }
        }

        HashMap<Bone, List<Bone>> childMap = new HashMap<>();
        for (i = 0; i < bones.size(); i++) {
            PmxBone b = bones.get(i);
            Bone bone = boneArray[i];
            int parentIndex = b.parentBoneIndex.intValue();
            Bone parentBone;
            if (parentIndex == -1) {
                if (childOfRoot.contains(bone)) parentBone = rootBone;
                else continue;
            } else {
                if (parentIndex < 0 || parentIndex >= boneArray.length) {
                    throw new PmxFormatException("PMX bone " + i
                            + " references invalid parent " + parentIndex);
                }
                parentBone = boneArray[parentIndex];
            }
            bone.setParent(parentBone);
            if (childMap.containsKey(parentBone)) {
                ArrayList<Bone> children = (ArrayList<Bone>) childMap.get(parentBone);
                if (!children.contains(bone)) children.add(bone);
            } else {
                childMap.put(parentBone, new ArrayList<>(List.of(bone)));
            }
        }

        for (Map.Entry<Bone, List<Bone>> entry : childMap.entrySet()) {
            Bone parent = entry.getKey();
            parent.setChildren(entry.getValue().toArray(new Bone[0]));
            entry.getValue().clear();
        }

        for (i = 0; i < sortedVertices.size(); i++) {
            PmxVertex v = sortedVertices.get(i);
            PmxBoneBinding b = v.binding;
            List<Pair<Bone, Float>> validWeights = new ArrayList<>(b.boneWeights.size());
            for (Map.Entry<Number, Float> entry : b.boneWeights.entrySet()) {
                int boneIndex = entry.getKey().intValue();
                if (boneIndex < 0 || boneIndex >= boneArray.length) {
                    continue;
                }
                Bone bone = boneArray[boneIndex];
                validWeights.add(Pair.of(bone, entry.getValue()));
            }
            Pair<Bone, Float>[] weights = validWeights.toArray(Pair[]::new);
            BoneBinding binding = new BoneBinding(weights, b.toBindingFunc(), b);
            verticesArray[i].setBinding(binding);
        }

        Bone[] pmxBoneArray = boneArray.clone();

        if (rootBone == null) {
            rootBone = createSyntheticRoot();
            boneArray = new Bone[]{rootBone};
        } else if (hasMultiRootBone) {
            Bone[] bones1 = new Bone[boneArray.length + 1];
            System.arraycopy(boneArray, 0, bones1, 1, boneArray.length);
            bones1[0] = rootBone;
            boneArray = bones1;
        }
        Skeleton skeleton = new Skeleton(boneArray, rootBone, new Anchor[0], null, new Transform());

        Model model = new Model(
                verticesArray,
                meshesArray,
                boneArray,
                skeleton,
                materialSet,
                MeshMode.TRIANGLES,
                getModelData(header, tail),
                null
        );
        buildMorphs(model, mappings, verticesArray, meshesArray, materialMap, pmxBoneArray);

        vertexMapping.clear();
        vertexIndices.clear();
        sortedVertices.clear();
        childOfRoot.clear();
        map.put(outputIdentifier, model);
    }

    /**
     * Creates an unrotated local bind transform from absolute PMX bone positions. An in-range
     * parent's position is subtracted from the child's; otherwise the current position is used
     * directly. Both positions are interpreted at their current scale.
     *
     * @param bones source bones in file-index order
     * @param current bone whose local bind translation is needed
     * @return a new transform containing the local translation
     */
    public Transform calculateBoneTransform(List<PmxBone> bones, PmxBone current) {
        Transform transform = new Transform();
        Vector3f localPosition = new Vector3f(current.position);
        int parentIndex = current.parentBoneIndex.intValue();
        if (parentIndex >= 0 && parentIndex < bones.size()) {
            localPosition.sub(bones.get(parentIndex).position);
        }
        transform.translate(localPosition);
        return transform;
    }

    private void setUVAndNormalForVertex(Number vertexIndex, Number unmappedIndex, Material material, Vertex[] vertices, Mesh mesh) {
        int indexVal = vertexIndex.intValue();
        Vertex v1 = vertices[indexVal];
        PmxVertex pmxVertex = this.vertices.get(unmappedIndex.intValue());
        Map<Mesh, HashMap<Material, Vector2f>> uvMap = v1.getUvs();
        Map<Mesh, Vector3f> normalMap = v1.getNormals();
        uvMap.computeIfAbsent(mesh, m -> new HashMap<>())
                .put(material, new Vector2f(pmxVertex.uv));
        normalMap.put(mesh, new Vector3f(pmxVertex.normal));
    }

    /**
     * Enters the texture-loading phase. In file order, each path is resolved to a backend key,
     * loaded, and registered on the builder under that key. Paths are passed unchanged to the
     * resolver, so the adapter chooses how to interpret them.
     *
     * @param builder material builder receiving the texture mappings
     * @param texturePaths PMX texture-table paths in file order
     */
    public void registerTextures(MaterialSetBuilder builder, List<String> texturePaths) {
        textureLoading = true;
        for (String str : texturePaths) {
            TextureIdentifier identifier = getTextureIdentifier(str);
            Texture texture = loadTexture(identifier);
            builder.registerTexture(identifier, texture);
        }
    }

    /**
     * Ends the texture-loading phase and passes each source material, in table order, to
     * {@link #buildMaterial(MaterialSetBuilder, PmxMaterial)}.
     *
     * @param builder material builder already populated with the model's texture mappings
     * @param materials PMX material table in file order
     */
    public void registerMaterials(MaterialSetBuilder builder, List<PmxMaterial> materials) {
        textureLoading = false;
        for (PmxMaterial material : materials) {
            buildMaterial(builder, material);
        }
    }

    /**
     * Adds one material to the builder. Supply at least one sprite for the material and finish
     * it under the supplied PMX material object so assembly can assign it to its consecutive
     * run of triangles.
     *
     * @param builder destination for the material, its textures and sprites
     * @param material source table entry to use as the material lookup key
     */
    public abstract void buildMaterial(MaterialSetBuilder builder, PmxMaterial material);

    /**
     * Resolves a path in the PMX texture table to the key accepted by this backend's texture
     * loader. The same key is used to register the returned texture on the material builder.
     *
     * @param texturePath path as decoded from the current model
     * @return the backend lookup key passed to texture loading and registration
     */
    public abstract TextureIdentifier getTextureIdentifier(String texturePath);

    /**
     * Converts one group of PMX vertices with equal position and binding into a model vertex.
     * Assembly later attaches the binding and records each source corner's UV and normal.
     *
     * @param first first source vertex encountered in this group
     * @param vertex nonempty collection of equal source entries, including the representative
     * @return vertex shared by the group's face corners
     */
    public abstract Vertex getVertex(PmxVertex first, Collection<PmxVertex> vertex);

    /**
     * Creates one triangle from mapped vertices in PMX face order. Supply a writable first
     * material slot so assembly can assign the material covering this triangle.
     *
     * @param v1 converted vertex for the first source index
     * @param v2 converted vertex for the second source index
     * @param v3 converted vertex for the third source index
     * @param mesh source triangle and its original indices
     * @return triangle mesh for the converted model
     */
    public abstract Mesh getMesh(Vertex v1, Vertex v2, Vertex v3, PmxMesh mesh);

    /**
     * Creates a runtime bone from the converted bind positions. All source bones have already
     * passed through {@link #scaleBone(PmxBone)}; assembly connects parents and children later.
     *
     * @param bones complete source skeleton in PMX index order
     * @param bone source bone to convert
     * @return runtime counterpart at this bone's PMX index
     */
    public abstract Bone getBone(List<PmxBone> bones, PmxBone bone);

    /**
     * Supplies model metadata from the file header. This is the fallback for adapters that
     * do not need the tail sections to produce metadata.
     *
     * @param header parsed header, including both sets of names and descriptions
     * @return backend model metadata, or {@code null} when none is needed
     */
    public abstract @Nullable ModelData getModelData(PmxHeader header);

    /**
     * Supplies the metadata attached to the assembled model. The default delegates to
     * {@link #getModelData(PmxHeader)}; override this overload to retain tail information.
     *
     * @param header parsed model header
     * @param tail parsed sections following the bone table
     * @return backend model metadata, or {@code null} when none is needed
     */
    public @Nullable ModelData getModelData(PmxHeader header, PmxTail tail) {
        return getModelData(header);
    }

    /**
     * Converts a vertex- or bone-morph displacement from PMX units into the same units as
     * the converted model geometry. The base implementation returns its argument unchanged.
     *
     * @param value mutable copy of the source displacement
     * @return displacement to apply in model units
     */
    protected Vector3f scaleMmdTranslation(Vector3f value) {
        return value;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void buildMorphs(Model model, int[] vertexMappings, Vertex[] builtVertices,
                             Mesh[] builtMeshes, Map<Object, Material> materialMap,
                             Bone[] pmxBones) {
        if (tail == null || tail.morphs().isEmpty()) return;
        Morph<String> runtime = model.getMorph();
        List<List<MorphType<?, ?, String>>> definitions = new ArrayList<>(tail.morphs().size());
        IdentityHashMap<Vertex, List<UvTarget>> uvTargets = new IdentityHashMap<>();
        for (Mesh mesh : builtMeshes) {
            for (Vertex vertex : mesh.getVertices()) {
                for (Material material : mesh.getMaterials()) {
                    if (vertex.getUV(mesh, material) != null) {
                        uvTargets.computeIfAbsent(vertex, ignored -> new ArrayList<>())
                                .add(new UvTarget(mesh, material));
                    }
                }
            }
        }

        for (PmxMorph pmxMorph : tail.morphs()) {
            String id = pmxMorph.localName();
            List<MorphType<?, ?, String>> current = new ArrayList<>();
            if (pmxMorph.kind() == MorphKind.VERTEX) {
                for (PmxMorphOffset raw : pmxMorph.offsets()) {
                    VertexOffset offset = (VertexOffset) raw;
                    Vertex vertex = mappedVertex(offset.vertexIndex(), vertexMappings, builtVertices);
                    if (vertex == null) continue;
                    Vector3f target = new Vector3f(vertex.getPosition())
                            .add(scaleMmdTranslation(new Vector3f(offset.displacement())));
                    current.add(new VertexPosMorph<>(vertex, id, target));
                }
            } else if (pmxMorph.kind() == MorphKind.BONE) {
                for (PmxMorphOffset raw : pmxMorph.offsets()) {
                    BoneOffset offset = (BoneOffset) raw;
                    if (offset.boneIndex() < 0 || offset.boneIndex() >= pmxBones.length) continue;
                    Bone bone = pmxBones[offset.boneIndex()];
                    Transform delta = new Transform()
                            .translate(scaleMmdTranslation(new Vector3f(offset.translation())))
                            .mul(new Quaternionf(offset.rotation()));
                    current.add(new BoneTransformMorph<>(bone, id, delta));
                }
            } else if (pmxMorph.kind() == MorphKind.UV) {
                for (PmxMorphOffset raw : pmxMorph.offsets()) {
                    UvOffset offset = (UvOffset) raw;
                    if (offset.layer() != 0) continue;
                    Vertex vertex = mappedVertex(offset.vertexIndex(), vertexMappings, builtVertices);
                    if (vertex == null) continue;
                    for (UvTarget uvTarget : uvTargets.getOrDefault(vertex, List.of())) {
                        Vector2f base = vertex.getUV(uvTarget.mesh(), uvTarget.material());
                        Vector2f target = new Vector2f(base).add(offset.displacement().x, offset.displacement().y);
                        current.add(new VertexUvMorph<>(vertex, id, uvTarget.mesh(), uvTarget.material(), target));
                    }
                }
            } else if (pmxMorph.kind() == MorphKind.MATERIAL) {
                for (PmxMorphOffset raw : pmxMorph.offsets()) {
                    MaterialOffset offset = (MaterialOffset) raw;
                    BlendMode mode = offset.operation() == 0 ? BlendMode.MULTIPLY : BlendMode.ADD;
                    if (offset.materialIndex() == -1) {
                        for (Material material : materialMap.values()) {
                            current.add(new MaterialColorMorph<>(material, id,
                                    new Vector4f(offset.diffuse()), mode));
                        }
                    } else if (offset.materialIndex() >= 0 && offset.materialIndex() < materials.size()) {
                        Material material = materialMap.get(materials.get(offset.materialIndex()));
                        if (material != null) current.add(new MaterialColorMorph<>(material, id,
                                new Vector4f(offset.diffuse()), mode));
                    }
                }
            }
            for (MorphType<?, ?, String> definition : current) runtime.addMorph(id, definition);
            definitions.add(current);
        }

        for (int index = 0; index < tail.morphs().size(); index++) {
            PmxMorph pmxMorph = tail.morphs().get(index);
            if (pmxMorph.kind() != MorphKind.GROUP && pmxMorph.kind() != MorphKind.FLIP) continue;
            GroupMorph<String> group = new GroupMorph<>(pmxMorph.localName());
            for (PmxMorphOffset raw : pmxMorph.offsets()) {
                GroupOffset offset = (GroupOffset) raw;
                if (offset.morphIndex() < 0 || offset.morphIndex() >= definitions.size()) continue;
                for (MorphType<?, ?, String> referenced : definitions.get(offset.morphIndex())) {
                    group.addHolder(new MorphHolder(referenced.getIdentifier(), referenced), offset.weight());
                }
            }
            runtime.addGroup(pmxMorph.localName(), group);
        }
    }

    private Vertex mappedVertex(int sourceIndex, int[] mappings, Vertex[] vertices) {
        if (sourceIndex < 0 || sourceIndex >= mappings.length) return null;
        int mapped = mappings[sourceIndex];
        return mapped >= 0 && mapped < vertices.length ? vertices[mapped] : null;
    }

    private int checkedVertexIndex(int index, int vertexCount) {
        if (index < 0 || index >= vertexCount) {
            throw new PmxFormatException("PMX surface references invalid vertex " + index
                    + " (vertex count " + vertexCount + ")");
        }
        return index;
    }

    private record UvTarget(Mesh mesh, Material material) {}

    private static Bone createSyntheticRoot() {
        // Keep synthetic roots out of the reader's PMX file-index mapping.
        return new Bone("dummy_root", new Transform(), null);
    }

    /**
     * Prepares a source bone in place before any runtime bones are constructed. Override to
     * convert the absolute bind position and applicable offsets into the model's units. The
     * base implementation leaves the source unchanged.
     *
     * @param bone parsed source bone for this build
     */
    public void scaleBone(PmxBone bone) {}

    /**
     * Selects the parsed header's charset on this instance's reusable text reader.
     *
     * @return the instance's reader configured for the current header
     * @throws IllegalStateException if the header has not been read
     */
    public TextLoader getTextLoader() {
        checkHeaderLoaded();
        textLoader.setEncoding(header.info.encoding);
        return textLoader;
    }

    /**
     * Selects the primitive reader for a PMX index. One- and two-byte vertex indices are
     * unsigned; the other index kinds use signed values. Four-byte indices use the same
     * 32-bit integer reader for every kind.
     *
     * @param isVertex true to use vertex-index signedness
     * @param index width in bytes from the PMX header (1, 2 or 4); values other than 2 or 4
     *         select the one-byte reader
     * @return primitive reader for the requested index representation
     */
    public StreamLoader getLoaderForIndexType(boolean isVertex, int index) {
        return switch (index) {
            case 2 -> isVertex ? BasicLoaders.USHORT : BasicLoaders.SHORT;
            case 4 -> BasicLoaders.INT;
            default -> isVertex ? BasicLoaders.UBYTE : BasicLoaders.BYTE;
        };
    }

    /**
     * Requires the parsed header before accessing its encoding or index widths.
     *
     * @throws IllegalStateException if this instance has no parsed header
     */
    public void checkHeaderLoaded() {
        if (header == null) {
            throw new IllegalStateException("Header must be loaded before accessing index loader");
        }
    }

    /**
     * Uses the current header's vertex index width to select the primitive reader.
     *
     * @return reader for unsigned one- or two-byte vertex indices, or four-byte integer indices
     * @throws IllegalStateException if the header has not been read
     */
    public StreamLoader vertexIndexLoader() {
        checkHeaderLoaded();
        return getLoaderForIndexType(true, header.info.vertexIndexSize);
    }

    /**
     * Uses the current header's material index width to select the primitive reader.
     *
     * @return reader for signed material indices at the declared width
     * @throws IllegalStateException if the header has not been read
     */
    public StreamLoader materialIndexLoader() {
        checkHeaderLoaded();
        return getLoaderForIndexType(false, header.info.materialIndexSize);
    }

    /**
     * Uses the current header's texture index width to select the primitive reader.
     *
     * @return reader for signed texture indices at the declared width
     * @throws IllegalStateException if the header has not been read
     */
    public StreamLoader textureIndexLoader() {
        checkHeaderLoaded();
        return getLoaderForIndexType(false, header.info.textureIndexSize);
    }

    /**
     * Uses the current header's bone index width to select the primitive reader.
     *
     * @return reader for signed bone indices at the declared width
     * @throws IllegalStateException if the header has not been read
     */
    public StreamLoader boneIndexLoader() {
        checkHeaderLoaded();
        return getLoaderForIndexType(false, header.info.boneIndexSize);
    }

    /**
     * Uses the current header's morph index width to select the primitive reader.
     *
     * @return reader for signed morph indices at the declared width
     * @throws IllegalStateException if the header has not been read
     */
    public StreamLoader morphIndexLoader() {
        checkHeaderLoaded();
        return getLoaderForIndexType(false, header.info.morphIndexSize);
    }

    /**
     * Uses the current header's rigid-body index width to select the primitive reader.
     *
     * @return reader for signed rigid-body indices at the declared width
     * @throws IllegalStateException if the header has not been read
     */
    public StreamLoader rigidBodyIndexLoader() {
        checkHeaderLoaded();
        return getLoaderForIndexType(false, header.info.rigidBodyIndexSize);
    }
}

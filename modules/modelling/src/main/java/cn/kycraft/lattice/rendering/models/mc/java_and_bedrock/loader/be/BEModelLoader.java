package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader.be;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.backend.RenderState;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.IdentifierHelper;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCMeshData;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCTextureData;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader.TextureLayer;
import cn.kycraft.lattice.rendering.models.mc.source.texture.LatticeTextureManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.MaterialSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.SkeletonBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Loader;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.BoneBindingData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.vertex.VertexData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.material.data.TextureData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.AnchorData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.SkeletonData;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import cn.kycraft.lattice.structure.Pair;
import lombok.Getter;
import net.minecraft.client.resources.model.Material;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.BiFunction;

/** Loads Bedrock geometry JSON into Lattice models and registers them by resource location. */
public class BEModelLoader extends Loader<JsonObject, ResourceLocation, String> {

    private final HashMap<ResourceLocation, Model> loadedModels;

    @Getter
    private final String nameSpace;

    /**
     * Creates a Bedrock model loader.
     *
     * @param name loader name
     * @param nameSpace resource namespace used by the loader
     */
    public BEModelLoader(String name, String nameSpace) {
        super(name);
        this.nameSpace = nameSpace;
        this.loadedModels = new HashMap<>();
        registerProcessor("root", new BEModelLayer());
        registerProcessor("texture_layer", new TextureLayer());
        registerProcessor("geometry_layer", new BEGeoLayer());
        registerProcessor("bone_layer", new BEBoneLayer());
        registerProcessor("cube_layer", new BECubeLayer());
        registerProcessor("locator_layer", new BELocatorLayer());
        registerProcessor("box_layer", new BEBoxLayerProcessor());
        registerProcessor("directional_layer", new BEDirectionalLayerProcessor());
    }


    /**
     * With a null output map, builds and stages a model from the current loader context.
     * With a non-null map, copies the staged models into it and clears the staging map.
     * @param resultMap destination for completed models, or {@code null} to stage the current model
     * @throws IllegalStateException if staging a model without a file identifier in the loader context
     * @throws IllegalArgumentException if an attached light visibility condition names a missing bone
     */
    @Override
    public void build(HashMap<ResourceLocation, Model> resultMap) {
        if (resultMap != null) {
            resultMap.putAll(loadedModels);
            loadedModels.clear();
            return;
        }
        BiFunction<
                SkeletonBuilder.AnchorRecord,
                List<Bone>, BoneBinding> anchorBindingFunc = (anchorRec, bones) -> {
            List<Pair<Bone, Float>> parentBones = new ArrayList<>(bones.size());
            for (String parentBoneName : anchorRec.parentBoneNames()) {
                for (Bone bone : bones) {
                    if (bone.getName().equals(parentBoneName)) {
                        parentBones.add(Pair.of(bone, 1f / bones.size()));
                        break;
                    }
                }
            }
            return new BoneBinding(
                    parentBones.toArray(new Pair[0]), BoneBindingFunc.BDEF, null
            );
        };

        BiFunction<
                SkeletonBuilder.VertexRecord,
                List<Bone>,
                BoneBinding> vertexBindingFunc = (vertexRec, bones) -> {
            List<Pair<Bone, Float>> parentBones = new ArrayList<>(bones.size());
            for (String parentBoneName : vertexRec.parentBoneNames()) {
                for (Bone bone : bones) {
                    if (bone.getName().equals(parentBoneName)) {
                        parentBones.add(Pair.of(bone, 1f / bones.size()));
                        break;
                    }
                }
            }
            return new BoneBinding(
                    parentBones.toArray(new Pair[0]), BoneBindingFunc.BDEF, null
            );
        };

        Skeleton skeleton = getBones().build(
                null,
                null,
                anchorBindingFunc,
                vertexBindingFunc
        );
        var components = (cn.kycraft.lattice.rendering.models.mc.component.ModelComponents) getContext().getData("model_components");
        if (components != null) components.apply(skeleton);
        Model model = new Model(
                            getVertices().toArray(new Vertex[0]),
                            getMeshes().toArray(new Mesh[0]),
                            skeleton.getBones(),
                            skeleton,
                            materialSetBuilder().endMaterialSet(),
                            MeshMode.QUADS,
                            getData(),
                     null
        );
        this.loadedModels.put(resolveModelIdentifier(), model);
    }

    /**
     * 模型注册 key 必须是模型文件的 ResourceLocation（文件路径），
     * 与模型管线中 RenderFeature 的 modelKey 语义一致——
     * createInstance(modelKey) 按文件路径查找 models 存储。
     * 不能使用 JSON 内的 identifier（可能含中文/空格，tryBuild 返回 null，
     * 且与 modelKey 对不上）。
     */
    private ResourceLocation resolveModelIdentifier() {
        Object identifier = getContext().getData("identifier");
        if (!(identifier instanceof ResourceLocation rl)) {
            throw new IllegalStateException("identifier not set in context - model cannot be registered");
        }
        return rl;
    }

    /**
     * Loads geometry from a JSON object and uses the model file's resource location as
     * the registration key, independently of the identifier inside the JSON. The built-in
     * geometry processor reads its root texture from the model's {@code textures.root} entry.
     * @param loc model file resource location
     * @param input parsed Bedrock model object
     * @return loaded models keyed by the model file location
     */
    @Override
    public HashMap<ResourceLocation, Model> load(ResourceLocation loc, JsonObject input) {
        getContext().setData("identifier", loc);
        return super.load(loc, input);
    }

    /**
     * Checks whether the loader accepts the supplied input type.
     * @param input candidate input
     * @return whether the input is a Gson JSON object
     */
    @Override
    public boolean isValidInput(Object input) {
        return input instanceof JsonObject;
    }

    /**
     * Texture layers resolve model textures during structural loading; there is no separate
     * texture result from this hook.
     * @param textureIdentifier texture key supplied by the caller
     * @return {@code null}
     */
    @Override
    public Texture loadTexture(Object textureIdentifier) {
        return null;
    }
}

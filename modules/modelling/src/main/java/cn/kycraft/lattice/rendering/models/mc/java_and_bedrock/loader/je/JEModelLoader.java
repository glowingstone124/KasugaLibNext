package cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.loader.je;

import com.google.gson.JsonObject;
import cn.kycraft.lattice.rendering.models.mc.component.ModelComponents;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.je.JEModelData;
import cn.kycraft.lattice.rendering.models.mc.util.ModelJson;
import cn.kycraft.lattice.utils.json.JsonFieldPolicy.DefaultOnMismatch;
import cn.kycraft.lattice.rendering.models.uml.loaders.SkeletonBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Loader;
import cn.kycraft.lattice.rendering.models.uml.loaders.structural.Processor;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.util.MeshMode;
import cn.kycraft.lattice.structure.Pair;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.function.BiFunction;

/**
 * Converts Java Edition model JSON into quad-based Lattice models, resolving parent
 * resources and caching merged data and output models for one resource generation.
 * Use each loader instance serially.
 */
public class JEModelLoader extends Loader<JsonObject, ResourceLocation, String> {

    private final Set<ResourceLocation> loadingStack = new HashSet<>();
    private final Set<ResourceLocation> loaded = new HashSet<>();
    private final Map<ResourceLocation, JEModelData> mergedDataCache = new HashMap<>();
    private final Map<ResourceLocation, HashMap<ResourceLocation, Model>> modelCache = new HashMap<>();
    private SourceManager<JsonObject> modelSourceManager;
    private static final Logger LOGGER = LoggerFactory.getLogger("JEPipeline");

    /**
     * Sets the JSON resource source used to resolve model parents. This assignment preserves
     * entries already cached for the current resource generation.
     * @param manager model JSON source, or {@code null} to leave parent loading unconfigured
     */
    public void setModelSourceManager(SourceManager<JsonObject> manager) {
        this.modelSourceManager = manager;
    }

    /**
     * Sets the source used to resolve model parents through the structural loader interface.
     * @param sourceManager source that supplies JSON model objects for resource IDs
     */
    @Override
    public void setSourceManager(SourceManager<?> sourceManager) {
        @SuppressWarnings("unchecked")
        SourceManager<JsonObject> casted = (SourceManager<JsonObject>) sourceManager;
        this.modelSourceManager = casted;
    }

    /**
     * Creates a loader with the built-in root, texture, element and directional processors.
     * @param name name passed to the structural loader
     */
    public JEModelLoader(String name) {
        super(name);
        registerProcessor("root", new JEModelLayer());
        registerProcessor("texture_layer", new JETextureLayer());
        registerProcessor("element_layer", new JEElementLayer());
        registerProcessor("directional_layer", new JEDirectionalLayerProcessor());
    }

    /**
     * Builds the current model and places it in the output map under its file identifier.
     * When model components are present, their skeleton and per-vertex bindings are used;
     * vertices without an explicit bone use the root.
     * @param resultMap destination for the converted model
     * @throws IllegalStateException if the current model file identifier is missing
     * @throws IllegalArgumentException if an explicit vertex binding or a light visibility condition names a missing bone
     */
    @Override
    public void build(HashMap<ResourceLocation, Model> resultMap) {
        SkeletonBuilder skeletonBuilder = getBones();
        
        skeletonBuilder.addBone("root", new Transform(), null, null);

        BiFunction<
                SkeletonBuilder.AnchorRecord,
                List<Bone>,
                BoneBinding
        > anchorBindingFunc = (anchorRec, bones) -> {
            List<Pair<Bone, Float>> parentBones = new ArrayList<>();
            return new BoneBinding(
                    parentBones.toArray(new Pair[0]),
                    null,
                    null
            );
        };

        BiFunction<
                SkeletonBuilder.VertexRecord,
                List<Bone>,
                BoneBinding
        > vertexBindingFunc = (vertexRec, bones) -> {
            List<Pair<Bone, Float>> parentBones = new ArrayList<>();
            return new BoneBinding(
                    parentBones.toArray(new Pair[0]),
                    null,
                    null
            );
        };

        Skeleton skeleton = skeletonBuilder.build(
                null,
                null,
                anchorBindingFunc,
                vertexBindingFunc
        );
        var components = (ModelComponents) getContext().getData("model_components");
        if (components != null && !components.isEmpty()) {
            skeleton = components.createSkeleton();
            var bindings = (java.util.Map<cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex, String>) getContext().getData("component_vertex_bones");
            for (var vertex : getVertices()) {
                String name = bindings.get(vertex);
                var bone = name == null ? skeleton.getRoot() : skeleton.getBoneMap().get(name);
                if (bone == null) throw new IllegalArgumentException(ModelComponents.KEY + ".bindings: missing bone " + name);
                vertex.setBinding(new BoneBinding(new Pair[]{Pair.of(bone, 1f)}, cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc.BDEF, null));
            }
            components.apply(skeleton);
        }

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

        ResourceLocation identifier = (ResourceLocation) getContext().getData("identifier");
        if (identifier == null) {
            throw new IllegalStateException("identifier not set in context - model cannot be registered");
        }
        resultMap.put(identifier, model);
    }

    /**
     * Resolves the parent chain, merges inherited model data, and caches the loaded output
     * for this resource generation. A cached result is returned in a separate map containing
     * the same model objects.
     * @param source model file resource identifier and generation-cache key
     * @param input parsed Java Edition model JSON
     * @return map of this model and any recursively resolved parent models
     * @throws IllegalStateException if the parent chain cycles, a required parent cannot be loaded,
     *         no root processor is registered, or the build has no identifier
     */
    @Override
    public HashMap<ResourceLocation, Model> load(ResourceLocation source, JsonObject input) {

        if (loaded.contains(source)) {
            HashMap<ResourceLocation, Model> cached = modelCache.get(source);
            return cached != null ? new HashMap<>(cached) : new HashMap<>();
        }

        if (loadingStack.contains(source)) {
            LOGGER.error("[JELoader] CIRCULAR parent dependency detected: {}", source);
            throw new IllegalStateException("Circular parent dependency detected: " + source);
        }
        loadingStack.add(source);
        try {
            JEModelData modelData = JEModelData.fromJson(input);
            modelData.setIdentifier(source);

            HashMap<ResourceLocation, Model> resultMap = new HashMap<>();

            String parentPath = ModelJson.GSON.fromJson(input, ParentInput.class).parent;
            if (parentPath != null) {
                ResourceLocation parentLoc = ResourceLocation.parse(parentPath);

                if (modelSourceManager == null) {
                    throw new IllegalStateException("modelSourceManager not set - parent loading is unavailable");
                }
                Optional<JsonObject> parentJsonOpt;
                try {
                    parentJsonOpt = this.modelSourceManager.load(parentLoc);
                } catch (Exception e) {
                    LOGGER.error("[JELoader] failed to load parent resource: {}", parentLoc, e);
                    throw new IllegalStateException("Failed to load parent resource: " + parentLoc, e);
                }
                if (parentJsonOpt.isEmpty()) {
                    LOGGER.error("[JELoader] parent resource NOT FOUND: {}", parentLoc);
                    throw new IllegalStateException("Parent resource not found: " + parentLoc);
                }
                JsonObject parentJson = parentJsonOpt.get();

                HashMap<ResourceLocation, Model> parentResult = this.load(parentLoc, parentJson);
                resultMap.putAll(parentResult);

                JEModelData parentData = mergedDataCache.get(parentLoc);
                if (parentData != null) {
                    modelData.setParent(parentData);
                    modelData.mergeFromParent();
                } else {
                    LOGGER.warn("[JELoader] parentData NOT FOUND in mergedDataCache for {}", parentLoc);
                }
            }

            mergedDataCache.put(source, modelData);

            getContext().setData("modelData", modelData);
            getContext().setData("identifier", source);

            Processor<JsonObject> processor = (Processor<JsonObject>) this.getProcessors().get("root");
            if (processor == null) {
                throw new IllegalStateException("No root processor registered");
            }
            processor.walk(input, this.getContext());

            build(resultMap);
            modelCache.put(source, new HashMap<>(resultMap));
            clear();

            loaded.add(source);
            return resultMap;
        } catch (RuntimeException | Error failure) {
            clear();
            throw failure;
        } finally {
            loadingStack.remove(source);
        }
    }

    /**
     * Drops every cache derived from resource contents. Kept out of {@link #clear()} because
     * {@code load} calls that after each model and parent recursion / root deduplication depend on
     * these entries within one generation.
     */
    @Override
    public void beginResourceReload() {
        loadingStack.clear();
        loaded.clear();
        mergedDataCache.clear();
        modelCache.clear();
        clear();
        materialSetBuilder().clear();
    }

    /**
     * Checks whether the input is a JSON object before processing.
     * @param input candidate model input
     * @return whether the input is a Gson JSON object
     */
    @Override
    public boolean isValidInput(Object input) {
        return input instanceof JsonObject;
    }

    /**
     * Textures are resolved by the model texture layer; this hook supplies no separate texture.
     * @param textureIdentifier requested texture key
     * @return {@code null}
     */
    @Override
    public Texture loadTexture(Object textureIdentifier) {
        return null;
    }

    /**
     * Clears per-model builder state while retaining the resource-generation caches.
     * Use {@link #beginResourceReload()} when resource contents are replaced.
     */
    @Override
    public void clear() {
        super.clear();
    }
    private static final class ParentInput { @DefaultOnMismatch String parent; }
}

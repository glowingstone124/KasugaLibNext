package cn.kycraft.lattice.rendering.models.mc.typo;

import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.backend.RenderState;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCTexture;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCTextureData;
import cn.kycraft.lattice.rendering.models.mc.typo.gltf_entry.GltfModelManifest;
import cn.kycraft.lattice.rendering.models.uml.loaders.MaterialSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.ModelLoader;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceManager;
import cn.kycraft.lattice.rendering.models.uml.loaders.sources.SourceType;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.typo.gltf.GltfAsset;
import cn.kycraft.lattice.rendering.models.uml.typo.gltf.GltfLoader;
import cn.kycraft.lattice.rendering.models.uml.typo.gltf.GltfModelConverter;
import cn.kycraft.lattice.structure.Pair;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.Minecraft;

import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Imports embedded glTF 2.0 and GLB models from Minecraft resource packs. A successful load
 * combines the model bytes with its optional {@code .gltf.json} sidecar, converts the asset
 * and registers decoded images with the model texture source.
 */
public final class KsgGltfLoader implements ModelLoader<byte[], ResourceLocation, Object> {
    private final String name;
    private final MaterialSetBuilder<Object> materialBuilder = new MaterialSetBuilder<>(this);
    private final HashMap<SourceType, HashMap<String, SourceManager<?>>> sidedSources = new HashMap<>();
    private final Map<ResourceLocation, GltfModelManifest> manifests = new ConcurrentHashMap<>();

    /**
     * Creates a loader with its own material builder, source registry and manifest cache.
     * @param name name returned to the model-pipeline registry
     */
    public KsgGltfLoader(String name) { this.name = name; }

    /**
     * Loads the embedded model and all supported animation clips. The current client resource
     * manager supplies the sidecar; its scale is applied during model conversion. Image resources
     * use the model namespace, a path-derived key and the image index. A successful conversion
     * replaces the cached manifest for this identifier.
     * @param identifier Minecraft model resource and key in the result map
     * @param input glTF or GLB bytes containing the buffers and images used by the importer
     * @return immutable single-entry map from the original identifier to its converted model
     * @throws IllegalArgumentException if reading the sidecar, parsing, texture creation or conversion fails
     */
    @Override
    public Map<ResourceLocation, Model> load(ResourceLocation identifier, byte[] input) {
        try {
            GltfModelManifest manifest = GltfModelManifest.load(
                    Minecraft.getInstance().getResourceManager(), identifier);
            GltfAsset asset = GltfLoader.loadAllAnimations(new ByteArrayInputStream(input));
            Model model = GltfModelConverter.convert(asset, manifest.modelScale(), (imageIndex, texture) -> {
                String base = identifier.getPath().replaceAll("[^a-z0-9/._-]", "_");
                ResourceLocation textureLocation = ResourceLocation.fromNamespaceAndPath(identifier.getNamespace(),
                        "textures/gltf/" + Integer.toUnsignedString(base.hashCode()) + "/" + imageIndex);
                Pair<ResourceLocation, java.awt.image.BufferedImage> source = Pair.of(textureLocation, texture.image());
                Constants.TEXTURE_BASIC.load(source);
                MCTextureData data = new MCTextureData(source, Constants.TEXTURE_BASIC);
                return new MCTexture(texture.name(),
                        () -> new net.minecraft.client.resources.model.Material(
                                RenderState.KSG_LAYER_0, textureLocation),
                        texture.image().getWidth(), texture.image().getHeight(), data);
            });
            manifests.put(identifier, manifest);
            return Map.of(identifier, model);
        } catch (Exception exception) {
            throw new IllegalArgumentException("Failed to load glTF model " + identifier, exception);
        }
    }

    /**
     * Returns the material-set builder retained by this loader.
     * @return this loader's shared material builder
     */
    @Override public MaterialSetBuilder<Object> materialSetBuilder() { return materialBuilder; }
    /**
     * Returns the registration name supplied at construction.
     * @return loader name
     */
    @Override public String getName() { return name; }
    /**
     * Checks whether the pipeline input has the byte-array type expected by {@link #load}.
     * @param input candidate pipeline input
     * @return true for a byte array, including an empty one; contents are parsed during loading
     */
    @Override public boolean isValidInput(Object input) { return input instanceof byte[]; }
    /**
     * Exposes the backing registry used by the model-loader source-manager API.
     * @return this loader's mutable map from source type to named managers
     */
    @Override public HashMap<SourceType, HashMap<String, SourceManager<?>>> getSidedSources() { return sidedSources; }
    /**
     * Leaves texture creation to model conversion, where the importer has the image bytes and index.
     * @param textureIdentifier texture lookup key supplied through the common loader interface
     * @return null; embedded images are registered by {@link #load}
     */
    @Override public Texture loadTexture(Object textureIdentifier) { return null; }

    /**
     * Looks up the sidecar settings saved by a successful model load. A failed reload leaves the
     * previously stored entry in place.
     * @param model non-null resource identifier used when loading the model
     * @return last successfully loaded manifest, including default settings, or empty before the first success
     */
    public Optional<GltfModelManifest> manifest(ResourceLocation model) {
        return Optional.ofNullable(manifests.get(model));
    }
}

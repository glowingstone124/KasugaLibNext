package cn.kycraft.lattice.rendering.models.mc.typo;

import com.mojang.logging.LogUtils;
import com.google.common.hash.Hashing;
import cn.kycraft.lattice.client.loading.LoadingIndicator;
import cn.kycraft.lattice.rendering.models.mc.Constants;
import cn.kycraft.lattice.rendering.models.mc.api.pbr.PbrConversionRegistry;
import cn.kycraft.lattice.rendering.models.mc.api.pbr.PbrConversionSettings;
import cn.kycraft.lattice.rendering.models.mc.api.pbr.PbrMaterialContext;
import cn.kycraft.lattice.rendering.models.mc.backend.RenderState;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCTexture;
import cn.kycraft.lattice.rendering.models.mc.java_and_bedrock.data.MCTextureData;
import cn.kycraft.lattice.rendering.models.mc.source.texture.CombinedTextureManager;
import cn.kycraft.lattice.rendering.models.mc.source.texture.bake.PbrBakeProfile;
import cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry.KsgPmxContext;
import cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry.ZipHelper;
import cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry.ZipResource;
import cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry.ZipMeta;
import cn.kycraft.lattice.rendering.models.uml.loaders.MaterialSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.SpriteSetBuilder;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.ContextData;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.SerialContext;
import cn.kycraft.lattice.rendering.models.uml.loaders.serial.byte_stream.StreamLoader;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelData;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Texture;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.PMXLoader;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.bone.PmxBone;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.MmdModelData;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.PmxTail;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.bone.PmxBoneBinding;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.header.PmxHeader;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.material.PmxMaterial;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.material.PmxMaterialData;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.mesh.PmxMesh;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.vertex.PmxVertex;
import cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.pmd.PmdToPmxConverter;
import cn.kycraft.lattice.structure.Pair;
import net.minecraft.client.renderer.texture.MissingTextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryUtil;
import org.slf4j.Logger;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;

/**
 * Loads PMX and PMD models from an MMD ZIP archive into the Minecraft model and
 * texture systems. Each load uses mutable working state; use an instance serially.
 */
public class KsgPmxLoader extends PMXLoader<ZipHelper, ResourceLocation, ZipResource, KsgPmxContext> {

    private static final Logger LOGGER = LogUtils.getLogger();

    private ZipHelper loadingFile;

    private ZipResource loadingModel;
    private ResourceLocation loadingModelLocation;
    private int loadingMaterialIndex;

    private final List<Pair<ZipResource, Texture>> loadedTextures;

    private final HashMap<ZipResource, Texture> loadedTextureMap;
    private final Map<PbrTextureVariantKey, Texture> loadedPbrTextureVariants;

    /**
     * Client texture fallbacks for failed decoding and untextured materials, respectively.
     */
    public final MCTexture MISSING, MISSING_TRANSPARENCY;

    private final Map<ResourceLocation, Map<String, ResourceLocation>> loadedModelMap;

    /**
     * Creates a loader with missing-image and transparent atlas fallbacks. Construct it after
     * the client reload-listener setup has initialized the shared texture manager.
     * @param name name passed to the base PMX loader
     */
    public KsgPmxLoader(String name) {
        super(name);
        loadingFile = null;
        loadingModel = null;
        loadingModelLocation = null;
        loadingMaterialIndex = 0;
        loadedTextures = new ArrayList<>();
        loadedTextureMap = new HashMap<>();
        loadedPbrTextureVariants = new HashMap<>();
        MISSING = new MCTexture("missingno",
                () -> new net.minecraft.client.resources.model.Material(
                        RenderState.KSG_LAYER_0, MissingTextureAtlasSprite.getLocation()
                ), 16, 16,
                new MCTextureData(
                        MissingTextureAtlasSprite.getLocation(),
                        Constants.TEXTURE_BASIC
                ));
        MISSING_TRANSPARENCY = new MCTexture("transparencyno",
                () -> new net.minecraft.client.resources.model.Material(
                        RenderState.KSG_LAYER_0, RenderState.DEFAULT_TRANSPARENCY
                ), 16, 16,
                new MCTextureData(
                        RenderState.DEFAULT_TRANSPARENCY,
                        Constants.TEXTURE_BASIC
                ));
        loadedModelMap = new HashMap<>();
    }

    /**
     * Builds a material and its sprite from the current PMX material slot. Decoded source
     * images can produce a PBR atlas variant using registered conversion rules.
     * @param builder material and sprite accumulator for the active model
     * @param material source material supplying texture index, color and render flags
     */
    @Override
    public void buildMaterial(MaterialSetBuilder builder, PmxMaterial material) {
        boolean useInternalToon = material.usingInternalTexture;
        int index = material.textureIndex.intValue();
        int materialIndex = loadingMaterialIndex++;
        Object identifier = getDefaultTextureIdentifier(index, loadedTextures);
        BufferedImage sourceImage = null;
        if (index >= 0 && index < loadedTextures.size()) {
            ZipResource sourceResource = loadedTextures.get(index).getFirst();
            Texture texture = loadedTextures.get(index).getSecond();
            if (texture.getData() instanceof MCTextureData data
                    && data.getIdentifier() instanceof Pair<?, ?> source
                && source.getFirst() instanceof ResourceLocation textureId
                && source.getSecond() instanceof BufferedImage image) {
                sourceImage = image;
                PbrBakeProfile automatic = PbrBakeProfile.from(material);
                PbrMaterialContext conversionContext = new PbrMaterialContext(
                        Objects.requireNonNull(loadingModelLocation), textureId, materialIndex,
                        material.localTextureName, material.engTextureName, material.metaData,
                        material.diffuseColor.x, material.diffuseColor.y, material.diffuseColor.z, material.diffuseColor.w,
                        material.specularColor.x, material.specularColor.y, material.specularColor.z,
                        material.ambientColor.x, material.ambientColor.y, material.ambientColor.z,
                        material.shininess, material.flags.noCull, material.flags.receiveShadow,
                        image.getWidth(), image.getHeight()
                );
                PbrConversionSettings settings = PbrConversionRegistry.apply(
                        conversionContext, automatic.toSettings()
                );
                PbrBakeProfile profile = PbrBakeProfile.from(settings);
                PbrTextureVariantKey variantKey = new PbrTextureVariantKey(sourceResource, profile);
                Texture variantTexture = loadedPbrTextureVariants.computeIfAbsent(
                        variantKey, ignored -> createPbrTextureVariant(texture, textureId, image, profile)
                );
                builder.registerTexture(variantKey, variantTexture);
                Constants.TEXTURE_BASIC.requestPbrBake(
                        ((MCTextureData) variantTexture.getData()).getIdentifier(), image, profile
                );
                identifier = variantKey;
            }
        }
        builder.setMaterialData(PmxMaterialData.from(material, sourceImage));
        if (identifier == null) {
            identifier = loadedTextures.get(index).getFirst();
        }
        builder.useTexture(identifier);
        final Object spriteTextureIdentifier = identifier;
        builder.addSpriteBuildingFunc((matb, sprb, mat) -> {
            SpriteSetBuilder spriteBuilder = (SpriteSetBuilder) sprb;
            spriteBuilder
                    .textureId(spriteTextureIdentifier)
                    .culled(!material.flags.noCull)
                    .shade(material.flags.drawShadow)
                    .color(new Vector4f(material.diffuseColor))
                    .endSprite();
        }).endMaterial(material);
    }

    private Texture createPbrTextureVariant(Texture sourceTexture, ResourceLocation sourceLocation,
                                            BufferedImage image, PbrBakeProfile profile) {
        ResourceLocation variantLocation = profile.variantLocation(sourceLocation);
        Pair<ResourceLocation, BufferedImage> variantIdentifier = Pair.of(variantLocation, image);
        CombinedTextureManager textureManager = Constants.TEXTURE_BASIC;
        net.minecraft.client.resources.model.Material atlasMaterial =
                new net.minecraft.client.resources.model.Material(RenderState.KSG_LAYER_0, variantLocation);
        MCTexture variant = new MCTexture(
                sourceTexture.getId() + "#" + variantLocation.getPath(),
                () -> atlasMaterial,
                sourceTexture.getWidth(), sourceTexture.getHeight(),
                new MCTextureData(variantIdentifier, textureManager)
        );
        textureManager.load(variantIdentifier);
        return variant;
    }

    /**
     * Selects a fallback for a PMX texture-table slot. Negative indices denote transparent
     * untextured material; invalid or unresolved slots select the missing atlas sprite.
     * @param index PMX material texture index
     * @param list indexed texture entries for the current model
     * @return fallback sprite identifier, or {@code null} if the slot has a resolved texture key
     */
    public ResourceLocation getDefaultTextureIdentifier(int index, List<?> list) {
        if (index < 0) return RenderState.DEFAULT_TRANSPARENCY;
        if (index >= list.size()) return MissingTextureAtlasSprite.getLocation();
        Object pair = list.get(index);
        if (!(pair instanceof Pair<?,?> p)) return MissingTextureAtlasSprite.getLocation();
        return p.getFirst() == null ? MissingTextureAtlasSprite.getLocation() : null;
    }

    /**
     * Resolves a normalized ZIP entry path relative to the current model directory first,
     * then relative to the root of the current archive.
     * @param texturePath texture reference from the model
     * @return matching ZIP resource, or {@code null} if the archive does not contain it
     */
    @Override
    public ZipResource getTextureIdentifier(String texturePath) {
        Objects.requireNonNull(loadingFile);
        Objects.requireNonNull(loadingModel);
        String normalized = ZipHelper.normalizeEntryName(texturePath);
        int slash = loadingModel.name().lastIndexOf('/');
        ZipResource relative = slash < 0 ? null : loadingFile.getResource(
                loadingModel.name().substring(0, slash + 1) + normalized
        );
        if (relative != null) return relative;
        ZipResource direct = loadingFile.getResource(normalized);
        if (direct == null) {
            LOGGER.warn("PMX texture '{}' (normalized to '{}') was not found in {}",
                    texturePath, normalized, loadingFile.getPath());
        }
        return direct;
    }

    /**
     * Decodes the archive texture, caches it and appends it to the model's indexed texture
     * list. TGA can use STB when ImageIO returns no image.
     * @param s ZIP texture entry
     * @return decoded or cached texture, or {@link #MISSING} after a decode failure
     */
    public Texture getTexture(ZipResource s) {
        try {
            // Include the archive: separate outfits often contain the same model.pmx and texture names.
            String modelKey = loadingModel == null ? "?" : loadingModel.name();
            ResourceLocation rl = textureLocation(s.file().getPath(), modelKey, s.name());
            if (loadedTextureMap.containsKey(s)) {
                Texture texture = loadedTextureMap.get(s);
                loadedTextures.add(Pair.of(s, texture));
                return texture;
            }
            ByteArrayInputStream bis = new ByteArrayInputStream(copyBytes(s.buffer()));
            BufferedImage image = ImageIO.read(bis);
            bis.close();
            if (image == null) {
                if (!s.name().toLowerCase(Locale.ROOT).endsWith(".tga")) {
                    throw new RuntimeException("Unsupported image format: " + s.name());
                }
                ByteBuffer bb = null;
                ByteBuffer copied = MemoryUtil.memAlloc(s.buffer().remaining());
                copied.order(ByteOrder.nativeOrder());
                copied.put(s.buffer().duplicate());
                copied.flip();

                IntBuffer w = MemoryUtil.memAllocInt(1);
                IntBuffer h = MemoryUtil.memAllocInt(1);
                IntBuffer comp = MemoryUtil.memAllocInt(1);

                try {
                    bb = STBImage.stbi_load_from_memory(copied, w, h, comp, 4);
                    if (bb == null) {
                        throw new RuntimeException("Failed to load TGA image: " + STBImage.stbi_failure_reason());
                    }
                    image = new BufferedImage(w.get(0), h.get(0), BufferedImage.TYPE_4BYTE_ABGR);
                    byte[] imageData = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
                    for (int i = 0; i < bb.remaining(); i += 4) {
                        // STBImage loads in RGBA, but BufferedImage expects ABGR, so we need to swap the R and B channels
                        byte r = bb.get(i);
                        byte g = bb.get(i + 1);
                        byte b = bb.get(i + 2);
                        byte a = bb.get(i + 3);

                        imageData[i] = a;
                        imageData[i + 1] = b;
                        imageData[i + 2] = g;
                        imageData[i + 3] = r;
                    }
                } finally {
                    MemoryUtil.memFree(copied);
                    MemoryUtil.memFree(w);
                    MemoryUtil.memFree(h);
                    MemoryUtil.memFree(comp);
                    if (bb != null) {
                        STBImage.stbi_image_free(bb);
                    }
                }
            }
            if (image.getType() != BufferedImage.TYPE_4BYTE_ABGR) {
                BufferedImage converted = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = converted.createGraphics();
                try {
                    g.setComposite(AlphaComposite.Src);
                    g.drawImage(image, 0, 0, null);
                } finally {
                    g.dispose();
                }
                image = converted;
            }
            CombinedTextureManager textureManager = Constants.TEXTURE_BASIC;
            int w = image.getWidth(), h = image.getHeight();
            net.minecraft.client.resources.model.Material mat = new net.minecraft.client.resources.model.Material(RenderState.KSG_LAYER_0, rl);
            Pair<ResourceLocation, BufferedImage> pair = Pair.of(rl, image);
            MCTextureData data = new MCTextureData(pair, textureManager);
            MCTexture mcTexture = new MCTexture(s.name(), () -> mat, w, h, data);
            loadedTextures.add(Pair.of(s, mcTexture));
            loadedTextureMap.put(s, mcTexture);
            return mcTexture;
        } catch (Exception e) {
            LOGGER.warn("Failed to decode PMX texture '{}'; using the missing texture", s.name(), e);
            loadedTextures.add(Pair.of(s, MISSING));
            loadedTextureMap.put(s, MISSING);
            return MISSING;
        }
    }

    static ResourceLocation textureLocation(Object archive, String modelEntry, String textureEntry) {
        String key = Objects.requireNonNull(archive) + "\0" + Objects.requireNonNull(modelEntry) + "\0"
                + Objects.requireNonNull(textureEntry);
        return ResourceLocation.fromNamespaceAndPath("lattice", "textures/pmx/"
                + Hashing.sha256().hashString(key, StandardCharsets.UTF_8));
    }

    /**
     * Builds a vertex at the active scale and scales any SDEF center and offsets on the
     * source vertex in place. Use within the loader's vertex-conversion pass.
     * @param first source vertex supplying position and binding
     * @param vertex non-empty source vertex collection
     * @return model vertex retaining the source PMX data
     * @throws IllegalArgumentException if the collection is empty or the source vertex is null
     */
    @Override
    public Vertex getVertex(PmxVertex first, Collection<PmxVertex> vertex) {
        if (vertex.isEmpty() || first == null) {
            throw new IllegalArgumentException("Vertex collection cannot be empty");
        }
        if (first.binding.type == PmxBoneBinding.BindingType.SDEF && first.binding.data != null) {
            first.binding.data.c().mul(activeModelScale());
            first.binding.data.r0().mul(activeModelScale());
            first.binding.data.r1().mul(activeModelScale());
        }
        Vector3f position = new Vector3f(first.position).mul(activeModelScale());
        return new Vertex(position, first);
    }

    /**
     * Wraps three converted vertices as a triangle with one material slot and source-face metadata.
     * @param v1 first vertex
     * @param v2 second vertex
     * @param v3 third vertex
     * @param mesh PMX face metadata
     * @return triangle mesh in the supplied vertex order
     */
    @Override
    public Mesh getMesh(Vertex v1, Vertex v2, Vertex v3, PmxMesh mesh) {
        return new Mesh(new Vertex[]{v1, v2, v3}, new Vector3f(), new Transform(), new Material[1], mesh);
    }

    /**
     * Builds a model bone with its local PMX name and the transform calculated from the source skeleton.
     * @param bones indexed source skeleton used for transform resolution
     * @param bone source bone to convert
     * @return model bone retaining PMX metadata
     */
    @Override
    public Bone getBone(List<PmxBone> bones, PmxBone bone) {
        return new Bone(bone.localBoneName, super.calculateBoneTransform(bones, bone), bone);
    }

    /**
     * Scales the source bone position and any vector-valued tail offset in place.
     * @param bone source bone; index-valued tail references are retained
     */
    @Override
    public void scaleBone(PmxBone bone) {
        bone.position.mul(activeModelScale());
        if (bone.tailObject instanceof Vector3f v) {
            v.mul(activeModelScale());
        }
    }

    /**
     * Applies the active model scale component by component to a morph displacement.
     * @param value mutable displacement vector
     * @return the supplied vector after scaling
     */
    @Override
    protected Vector3f scaleMmdTranslation(Vector3f value) {
        return value.mul(activeModelScale());
    }

    /**
     * Returns header-only model metadata.
     * @param header parsed PMX header
     * @return supplied header
     */
    @Override
    public @Nullable ModelData getModelData(PmxHeader header) {
        return header;
    }

    /**
     * Builds metadata from the parsed header and tail, recording the model scale and loaded bone count.
     * @param header parsed PMX header
     * @param tail PMX sections following the bone data
     * @return MMD metadata for the converted model
     */
    @Override
    public @Nullable ModelData getModelData(PmxHeader header, PmxTail tail) {
        return new MmdModelData(header, tail, activeModelScale(), getBones().size());
    }

    private Vector3f activeModelScale() {
        return loadingFile == null
                ? new Vector3f(ZipMeta.DEFAULT_MODEL_SCALE)
                : loadingFile.getModelScale();
    }

    /**
     * Leaves the input buffer and serialization context unchanged at the start of the loader chain.
     * @param buffer current model byte buffer
     * @param context active model serialization context
     */
    @Override
    public void beforeAllLoaders(ByteBuffer buffer, SerialContext<KsgPmxContext> context) {}

    /**
     * Leaves the input buffer and serialization context unchanged before an individual decoder.
     * @param loader upcoming decoder
     * @param buffer current model byte buffer
     * @param context active model serialization context
     */
    @Override
    public void beforeLoader(StreamLoader loader, ByteBuffer buffer, SerialContext<KsgPmxContext> context) {}

    /**
     * Opens the active model's bytes at offset zero, preserving the entry byte order,
     * or supplies a converted PMX buffer for a PMD entry.
     * @param input archive passed to the loader; the active entry is selected by {@link #load(ResourceLocation, ZipHelper)}
     * @return readable model buffer
     */
    @Override
    public ByteBuffer getAsByteBuffer(ZipHelper input) {
        Objects.requireNonNull(loadingFile);
        Objects.requireNonNull(loadingModel);
        ByteBuffer buffer = loadingModel.buffer().duplicate();
        buffer.order(loadingModel.buffer().order());
        buffer.position(0);
        if (buffer.remaining() >= 3 && buffer.get(0) == 'P' && buffer.get(1) == 'm' && buffer.get(2) == 'd') {
            return new PmdToPmxConverter().convert(buffer);
        }
        return buffer;
    }

    /**
     * Checks the expected archive wrapper type before model loading.
     * @param input candidate loader input
     * @return whether the input is a {@link ZipHelper}
     */
    @Override
    public boolean isValidInput(Object input) {
        return input instanceof ZipHelper;
    }

    @Override
    public @Nullable <T> T getSource(String type, String sourceManagerName, String sourceName) {
        return super.getSource(type, sourceManagerName, sourceName);
    }

    /**
     * Resolves a texture during the texture pass or looks up a previously decoded texture.
     * During the texture pass a null key reserves a missing-texture slot in the model table.
     * @param textureIdentifier ZIP resource key, or {@code null} for an unresolved resource
     * @return loaded or cached texture, or {@code null} for a null key or uncached lookup
     */
    @Override
    public Texture loadTexture(Object textureIdentifier) {
        if (isTextureLoading()) {
            if (textureIdentifier == null) {
                loadedTextures.add(
                        Pair.of(
                                null, MISSING
                        )
                );
                return null;
            }
            return this.getTexture((ZipResource) textureIdentifier);
        } else if (textureIdentifier == null) {
            return null;
        }
        return loadedTextureMap.get(textureIdentifier);
    }

    /**
     * Builds the model identifier below the archive path, using the lowercased ZIP entry.
     * For an invalid entry path it retries with a numeric filename ending in {@code .pmx}.
     * @param fileLoc archive resource location
     * @param resource model entry in the archive
     * @return model identifier, or {@code null} if neither path is valid
     */
    public ResourceLocation getLocation(ResourceLocation fileLoc, ZipResource resource) {
        String filePath = fileLoc.getPath();
        String convertNameAsDir = filePath.endsWith(".pmx.zip")
                ? filePath.substring(0, filePath.length() - ".pmx.zip".length()) + "/"
                : filePath + "/";
        String resourceName = resource.name().toLowerCase(Locale.ROOT);
        ResourceLocation loc = ResourceLocation.tryBuild(
                fileLoc.getNamespace(),
                convertNameAsDir + resourceName
        );
        if (loc == null) {
            loc = ResourceLocation.tryBuild(
                    fileLoc.getNamespace(),
                    convertNameAsDir + Integer.toUnsignedString(resourceName.hashCode()) + ".pmx"
            );
        }
        return loc;
    }

    /**
     * Looks up the identifier recorded for an archive entry after loading.
     * @param fileLoc exact archive resource location
     * @param name ZIP entry name, matched case-insensitively
     * @return recorded model identifier, or {@code null} if none is mapped
     */
    public ResourceLocation getLocByFileAndName(ResourceLocation fileLoc, String name) {
        String lowerName;
        for (ResourceLocation loc : loadedModelMap.keySet()) {
            if (!loc.equals(fileLoc)) continue;
            Map<String, ResourceLocation> map = loadedModelMap.get(loc);
            lowerName = name.toLowerCase(Locale.ROOT);
            if (map.containsKey(lowerName)) {
                return map.get(lowerName);
            }
        }
        return null;
    }

    /**
     * Loads every PMX or PMD entry in the archive and records model identifiers for later
     * lookup. Temporary textures and material-building state are cleared when loading exits.
     * @param s archive resource location
     * @param input ZIP archive to scan
     * @return models keyed by their resource identifiers; empty when no MMD entry exists
     */
    @Override
    public Map<ResourceLocation, Model> load(ResourceLocation s, ZipHelper input) {
        loadedTextures.clear();
        loadedTextureMap.clear();
        loadedPbrTextureVariants.clear();
        loadingFile = input;
        try {
            List<ZipResource> models = input.searchNameForResource(name -> {
                String lower = name.toLowerCase(Locale.ROOT);
                return lower.endsWith(".pmx") || lower.endsWith(".pmd");
            });
            if (models.isEmpty()) return new HashMap<>();
            Map<ResourceLocation, Model> result = new HashMap<>();
            for (int modelIndex = 0; modelIndex < models.size(); modelIndex++) {
                ZipResource model = models.get(modelIndex);
                LoadingIndicator.label("Loading MMD " + model.name() + " (" + (modelIndex + 1) + "/" + models.size() + ")");
                loadingModel = model;
                registerDefaultTextures();
                ResourceLocation rl = getLocation(s, model);
                loadingModelLocation = rl;
                loadingMaterialIndex = 0;
                Map<ResourceLocation, Model> loadedModels = super.load(rl, input);
                result.putAll(loadedModels);
                LOGGER.info("Loaded MMD model '{}' from {} as {} ({} model entries, {} textures)",
                        model.name(), s, rl, loadedModels.size(), loadedTextures.size());
                this.loadedModelMap.computeIfAbsent(s, k -> new HashMap<>())
                        .put(model.name().toLowerCase(Locale.ROOT), rl);
                loadedTextures.clear();
            }
            return result;
        } finally {
            loadingModel = null;
            loadingModelLocation = null;
            loadingMaterialIndex = 0;
            loadingFile = null;
            loadedTextures.clear();
            loadedTextureMap.clear();
            loadedPbrTextureVariants.clear();
            materialSetBuilder().clear();
        }
    }

    private void registerDefaultTextures() {
        materialSetBuilder().registerTexture(RenderState.DEFAULT_TRANSPARENCY, MISSING_TRANSPARENCY);
        materialSetBuilder().registerTexture(MissingTextureAtlasSprite.getLocation(), MISSING);
    }

    private byte[] copyBytes(ByteBuffer source) {
        ByteBuffer duplicate = source.duplicate();
        duplicate.position(0);
        byte[] bytes = new byte[duplicate.remaining()];
        duplicate.get(bytes);
        return bytes;
    }

    private record PbrTextureVariantKey(ZipResource source, PbrBakeProfile profile) {}

}

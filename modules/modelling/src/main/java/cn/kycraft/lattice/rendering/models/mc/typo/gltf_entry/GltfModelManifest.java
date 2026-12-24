package cn.kycraft.lattice.rendering.models.mc.typo.gltf_entry;

import cn.kycraft.lattice.rendering.models.mc.util.ModelJson;
import com.google.gson.JsonParseException;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.joml.Vector3f;

import java.io.IOException;
import java.util.Objects;

/**
 * Optional {@code <model>.gltf.json} sidecar for glTF resource metadata.
 *
 * @param modelScale model scale vector
 * @param ragdollConfig optional ragdoll configuration id
 */
public record GltfModelManifest(Vector3f modelScale, ResourceLocation ragdollConfig) {
    /**
     * Shared default for missing scale settings, initially one on each axis. Constructing a
     * manifest takes a copy of its component values.
     */
    public static final Vector3f DEFAULT_MODEL_SCALE = new Vector3f(1f);

    /**
     * Copies and validates the three scale components.
     * @param modelScale finite positive scale on every axis
     * @param ragdollConfig ragdoll resource location, or null
     * @throws NullPointerException if the scale is null
     * @throws IllegalArgumentException if a scale component is non-finite or not positive
     */
    public GltfModelManifest {
        modelScale = new Vector3f(Objects.requireNonNull(modelScale, "modelScale"));
        if (!modelScale.isFinite() || modelScale.x <= 0f || modelScale.y <= 0f || modelScale.z <= 0f) {
            throw new IllegalArgumentException("modelScale components must be finite and positive");
        }
    }

    /**
     * Provides scale values the caller can adjust independently of the manifest.
     * @return a new vector containing this manifest's scale
     */
    @Override public Vector3f modelScale() { return new Vector3f(modelScale); }

    /**
     * Reads the sidecar located by {@link #locationFor}. A missing resource yields the default
     * scale and no ragdoll; an existing resource is read and closed before returning.
     * @param manager Minecraft resource manager used for the sidecar lookup
     * @param modelLocation model whose sidecar is requested
     * @return parsed settings, or default settings when no sidecar is present
     * @throws IOException if the resource cannot be read or its JSON, scale or ragdoll ID is invalid
     * @throws NullPointerException if the manager or model location is null
     */
    public static GltfModelManifest load(ResourceManager manager,
                                         ResourceLocation modelLocation) throws IOException {
        Objects.requireNonNull(manager, "manager");
        ResourceLocation manifestLocation = locationFor(modelLocation);
        Resource resource = manager.getResource(manifestLocation).orElse(null);
        if (resource == null) return new GltfModelManifest(DEFAULT_MODEL_SCALE, null);
        try (var reader = resource.openAsReader()) {
            Input input = Objects.requireNonNull(ModelJson.GSON.fromJson(reader, Input.class), "manifest");
            ResourceLocation ragdoll = input.ragdoll == null ? null : ResourceLocation.tryParse(input.ragdoll);
            if (input.ragdoll != null && ragdoll == null) throw new JsonParseException("ragdoll must be a resource location");
            return new GltfModelManifest(input.modelScale.value(), ragdoll);
        } catch (RuntimeException exception) {
            throw new IOException("Invalid glTF model manifest: " + manifestLocation, exception);
        }
    }

    /**
     * Builds a sibling resource ID in the same namespace by replacing the model path's last
     * extension with {@code .gltf.json}, or appending it to an extensionless path.
     * @param modelLocation original model resource ID
     * @return location of its optional glTF sidecar
     * @throws NullPointerException if the model ID is null
     */
    public static ResourceLocation locationFor(ResourceLocation modelLocation) {
        Objects.requireNonNull(modelLocation, "modelLocation");
        String path = modelLocation.getPath();
        int extension = path.lastIndexOf('.');
        String base = extension < 0 ? path : path.substring(0, extension);
        return ResourceLocation.fromNamespaceAndPath(modelLocation.getNamespace(), base + ".gltf.json");
    }

    private static final class Input {
        ModelJson.Scale modelScale = new ModelJson.Scale(DEFAULT_MODEL_SCALE);
        String ragdoll;
    }
}

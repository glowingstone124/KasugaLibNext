package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.core.vfs.VfsPath;
import cn.kycraft.lattice.core.vfs.VirtualFileSystem;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Client-side index of previewable project resources and name resolution for
 * {@code /lattice_preview place [name|resource]}.
 *
 * <p>The index caches the sorted project slugs collected from the live pack model directory and
 * the optional {@code resources} array carried by the publication marker. Additions beyond the
 * preview model itself become tab completions for the command argument.
 */
public final class LivePreviewIndex {
    private static final String LIVE_NAMESPACE = "lattice_live";
    private static final VfsPath PACK_MODELS_DIR = VfsPath.of("assets/lattice_live/models");
    private static final VfsPath SYNC_MARKER = VfsPath.of(".lattice-sync.json");
    private static final int MAX_MARKER_BYTES = 8192;
    private static final String PREVIEW_PATH = "models/preview.bbmodel";
    private static final String RESERVED_PREVIEW = "preview";
    private static final String RESERVED_MODEL_PROXY = "model_proxy";

    /**
     * Resolved model binding for a preview placement request.
     *
     * @param model complete model resource location
     * @param displayName short human-readable name stored in the preview block entity
     * @param projectName normalized project slug, or {@code null} for an explicit resource id
     */
    public record ResolvedModel(ResourceLocation model, String displayName, @Nullable String projectName) {
        /**
         * Creates a validated placement binding.
         *
         * @throws NullPointerException if the model or display name is null
         */
        public ResolvedModel {
            Objects.requireNonNull(model, "model");
            Objects.requireNonNull(displayName, "displayName");
        }
    }

    private static volatile List<String> projectNames = List.of();
    private static volatile List<String> resourceIds = List.of();
    private static volatile @Nullable String lastPublishedName;

    private LivePreviewIndex() {
    }

    /**
     * Returns the cached sorted project slugs offered for tab completion.
     *
     * @return immutable project-name list
     */
    public static List<String> projectNames() {
        return projectNames;
    }

    /**
     * Returns the cached complete preview resource ids.
     *
     * @return immutable ordered resource-id list
     */
    public static List<String> resourceIds() {
        return resourceIds;
    }

    /**
     * Returns the project slug of the marker's most recently published resource, when known.
     *
     * @return normalized project name of the last successful publication, or null
     */
    public static @Nullable String lastPublishedName() {
        return lastPublishedName;
    }

    /** Clears the cached index, for example when leaving a world. */
    public static void clear() {
        projectNames = List.of();
        resourceIds = List.of();
        lastPublishedName = null;
    }

    /**
     * Rebuilds the cache from model directory files and the marker's optional resource list.
     *
     * @param vfs live pack virtual file system
     */
    public static void refreshFromVfs(VirtualFileSystem vfs) {
        Set<String> found = new LinkedHashSet<>();
        try {
            if (vfs.isDirectory(PACK_MODELS_DIR)) {
                for (VfsPath path : vfs.walk(PACK_MODELS_DIR)) {
                    if (!vfs.isRegularFile(path)) {
                        continue;
                    }
                    String relative = PACK_MODELS_DIR.relativize(path).asString();
                    String resourceId = LIVE_NAMESPACE + ":models/" + relative;
                    if (isIndexableResource(resourceId)) {
                        found.add(resourceId);
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // The directory may be in flux while the plugin writes; keep whatever was readable.
        }
        String publishedName = null;
        try {
            if (vfs.isRegularFile(SYNC_MARKER) && vfs.stat(SYNC_MARKER).size() <= MAX_MARKER_BYTES) {
                String marker = vfs.readString(SYNC_MARKER);
                found.addAll(parseMarkerResources(marker));
                String published = parseMarkerPublishedResource(marker);
                if (published != null && !published.isBlank()) {
                    found.add(published);
                    ResourceLocation location = parseIndexResource(published);
                    if (location != null) {
                        publishedName = projectSlug(location.getPath());
                    }
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // An incomplete marker is reported by the sync poller; the index still uses files.
        }
        update(found);
        lastPublishedName = publishedName;
    }

    /**
     * Parses the marker's top-level {@code resource} field identifying the last published model.
     *
     * @param markerJson marker JSON or {@code null}
     * @return published resource id, or null when absent or malformed
     */
    public static @Nullable String parseMarkerPublishedResource(@Nullable String markerJson) {
        if (markerJson == null || markerJson.isBlank()) {
            return null;
        }
        try {
            JsonElement root = JsonParser.parseString(markerJson);
            if (!root.isJsonObject()) {
                return null;
            }
            JsonElement resource = root.getAsJsonObject().get("resource");
            if (resource == null || !resource.isJsonPrimitive()
                    || !resource.getAsJsonPrimitive().isString()) {
                return null;
            }
            String value = resource.getAsString().trim();
            return value.isEmpty() ? null : value;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Replaces the cached index from raw resource ids or relative model paths.
     *
     * @param resources resource ids such as {@code lattice_live:models/foo.bbmodel} or paths such
     *                  as {@code models/foo.bbmodel}
     */
    public static synchronized void update(Collection<String> resources) {
        Set<String> ids = new TreeSet<>();
        Set<String> names = new TreeSet<>();
        for (String raw : resources) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            ResourceLocation parsed = parseIndexResource(raw.trim());
            if (parsed == null) {
                continue;
            }
            String id = parsed.toString();
            ids.add(id);
            String slug = projectSlug(parsed.getPath());
            if (slug != null) {
                names.add(slug);
            }
        }
        resourceIds = List.copyOf(ids);
        projectNames = List.copyOf(names);
    }

    /**
     * Parses an optional {@code resources} array from the publication marker.
     *
     * @param markerJson marker JSON or {@code null}
     * @return resource-id strings found in the marker; empty when absent or malformed
     */
    public static List<String> parseMarkerResources(@Nullable String markerJson) {
        if (markerJson == null || markerJson.isBlank()) {
            return List.of();
        }
        try {
            JsonElement root = JsonParser.parseString(markerJson);
            if (!root.isJsonObject()) {
                return List.of();
            }
            JsonObject object = root.getAsJsonObject();
            if (!object.has("resources") || !object.get("resources").isJsonArray()) {
                return List.of();
            }
            JsonArray array = object.getAsJsonArray("resources");
            List<String> result = new ArrayList<>(array.size());
            for (JsonElement element : array) {
                if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                    result.add(element.getAsString());
                }
            }
            return List.copyOf(result);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    /**
     * Returns the default preview placement binding.
     *
     * @return binding for {@code lattice_live:models/preview.bbmodel}
     */
    public static ResolvedModel defaultModel() {
        return new ResolvedModel(
                ResourceLocation.fromNamespaceAndPath(LIVE_NAMESPACE, PREVIEW_PATH),
                RESERVED_PREVIEW,
                null
        );
    }

    /**
     * Resolves an optional command argument to a model binding.
     *
     * <p>A blank argument selects the default preview model. An argument containing {@code :} is
     * treated as a complete resource id ending in {@code .bbmodel} or {@code .json}; otherwise the
     * argument is normalized as a project slug and mapped to
     * {@code lattice_live:models/<slug>.bbmodel}, with the reserved slugs
     * {@code preview}/{@code model_proxy} rewritten to {@code preview_project}/{@code model_proxy_project}.
     *
     * @param argument optional command argument
     * @return resolved model binding
     * @throws IllegalArgumentException with a readable message when the argument is invalid
     */
    public static ResolvedModel resolve(@Nullable String argument) {
        if (argument == null || argument.isBlank()) {
            return defaultModel();
        }
        String raw = argument.trim();
        if (raw.indexOf(':') >= 0) {
            ResourceLocation location = ResourceLocation.tryParse(raw);
            if (location == null) {
                throw new IllegalArgumentException("无效的资源 ID：" + raw);
            }
            String path = location.getPath();
            if (!(path.endsWith(".bbmodel") || path.endsWith(".json"))) {
                throw new IllegalArgumentException("预览模型必须是 .bbmodel 或 .json 文件：" + raw);
            }
            if (path.contains("..") || path.startsWith("/")) {
                throw new IllegalArgumentException("无效的模型资源路径：" + raw);
            }
            return new ResolvedModel(location, displayNameFromPath(path, raw), null);
        }
        String slug = normalizeProjectSlug(raw);
        if (slug == null) {
            throw new IllegalArgumentException(
                    "项目名只能使用英文小写字母、数字、下划线、点和连字符：" + raw);
        }
        String mapped = mapReservedSlug(slug);
        ResourceLocation location = ResourceLocation.fromNamespaceAndPath(
                LIVE_NAMESPACE, "models/" + mapped + ".bbmodel");
        return new ResolvedModel(location, mapped, mapped);
    }

    /**
     * Normalizes one project name using the shared mapping rules.
     *
     * @param raw project input
     * @return normalized valid slug, or {@code null} when characters are not permitted
     */
    public static @Nullable String normalizeProjectSlug(String raw) {
        if (raw == null) {
            return null;
        }
        String normalized = Normalizer.normalize(raw.trim(), Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        if (!normalized.matches("[a-z0-9][a-z0-9_.-]*")) {
            return null;
        }
        return normalized;
    }

    private static String mapReservedSlug(String slug) {
        if (RESERVED_PREVIEW.equals(slug)) {
            return "preview_project";
        }
        if (RESERVED_MODEL_PROXY.equals(slug)) {
            return "model_proxy_project";
        }
        return slug;
    }

    private static @Nullable ResourceLocation parseIndexResource(String raw) {
        String id = raw.indexOf(':') >= 0 ? raw : LIVE_NAMESPACE + ":" + raw;
        ResourceLocation location = ResourceLocation.tryParse(id);
        if (location == null || !LIVE_NAMESPACE.equals(location.getNamespace())) {
            return null;
        }
        return isIndexableResource(location.toString()) ? location : null;
    }

    private static boolean isIndexableResource(String resourceId) {
        ResourceLocation location = ResourceLocation.tryParse(resourceId);
        if (location == null || !LIVE_NAMESPACE.equals(location.getNamespace())) {
            return false;
        }
        return projectSlug(location.getPath()) != null;
    }

    private static @Nullable String projectSlug(String path) {
        if (!path.startsWith("models/") || !path.endsWith(".bbmodel")
                || PREVIEW_PATH.equals(path)) {
            return null;
        }
        String slug = path.substring("models/".length(), path.length() - ".bbmodel".length());
        if (slug.isEmpty() || slug.indexOf('/') >= 0 || !slug.matches("[a-z0-9][a-z0-9_.-]*")) {
            return null;
        }
        return slug;
    }

    private static String displayNameFromPath(String path, String fallback) {
        int slash = path.lastIndexOf('/');
        String fileName = slash >= 0 ? path.substring(slash + 1) : path;
        int dot = fileName.lastIndexOf('.');
        String stem = dot > 0 ? fileName.substring(0, dot) : fileName;
        String display = stem.isBlank() ? fallback : stem;
        return display.length() <= 128 ? display : display.substring(0, 128);
    }
}

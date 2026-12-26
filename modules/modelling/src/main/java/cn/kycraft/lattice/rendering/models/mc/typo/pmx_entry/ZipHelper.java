package cn.kycraft.lattice.rendering.models.mc.typo.pmx_entry;

import lombok.Getter;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Predicate;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

/**
 * In-memory view of the non-directory entries in an MMD model archive. Name lookup
 * uses case-independent, slash-separated member keys; entry-object lookup uses the
 * archive's own {@link ZipEntry} objects. Buffers and their positions are shared
 * between lookups. For an independent read position, duplicate the returned buffer
 * and set the duplicate's byte order for the format being read.
 *
 * <p>Constructors read from caller-owned archive handles; the static factories open
 * and close the inputs they create. Close the helper when finished with its resources.
 */
public class ZipHelper implements AutoCloseable {

    private static final List<Charset> LEGACY_ZIP_CHARSETS = List.of(
            Charset.forName("windows-31j"),
            Charset.forName("GB18030"),
            Charset.forName("IBM437")
    );

    @Getter
    private final Map<ZipEntry, ByteBuffer> entries;

    @Getter
    private final Map<String, ZipEntry> entryNameMap;

    private final Map<ZipEntry, List<ZipEntry>> entryTree;

    @Getter
    private final Object path;

    private final Vector3f modelScale;

    /**
     * Reads a caller-owned archive into memory using the default PMX-to-world scale.
     * This constructor does not close the file.
     *
     * @param file open ZIP file supplying the model's entries
     * @throws RuntimeException if an entry cannot be read
     */
    public ZipHelper(ZipFile file) {
        this(file, new Vector3f(ZipMeta.DEFAULT_MODEL_SCALE));
    }

    /**
     * Reads the non-directory entries from an open file and copies the supplied scale.
     * The file name identifies the resulting helper. The caller still owns the file.
     *
     * @param file open ZIP file supplying the entries
     * @param modelScale finite, positive per-axis PMX-to-world scale
     * @throws IllegalArgumentException if a scale component is nonpositive or non-finite
     * @throws RuntimeException if an entry cannot be read
     */
    public ZipHelper(ZipFile file, Vector3f modelScale) {
        List<ZipEntry> entriesList = (List<ZipEntry>) file.stream().toList();
        entryNameMap = new HashMap<>();
        this.entries = new HashMap<>();
        entryTree = new HashMap<>();
        for (ZipEntry entry : entriesList) {
            try {
                if (!entry.isDirectory()) {
                    byte[] entryData = file.getInputStream(entry).readAllBytes();
                    ByteBuffer buffer = ByteBuffer.allocate(entryData.length);
                    buffer.order(ByteOrder.nativeOrder());
                    buffer.put(entryData);
                    buffer.flip();
                    entries.put(entry, buffer);
                    entryNameMap.put(normalizeEntryName(entry.getName()), entry);
                }
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
        path = file.getName();
        this.modelScale = checkedScale(modelScale);
    }

    /**
     * Reads the remaining entries of a caller-owned ZIP stream using the default model
     * scale. Read entries are closed; the stream itself is left open.
     *
     * @param rl resource identifier retained as the archive's origin
     * @param stream stream positioned to supply the archive entries
     * @throws RuntimeException if an entry cannot be read
     */
    public ZipHelper(ResourceLocation rl, ZipInputStream stream) {
        this(rl, stream, new Vector3f(ZipMeta.DEFAULT_MODEL_SCALE));
    }

    /**
     * Consumes the remaining ZIP entries, retaining non-directory contents as shared
     * buffers. The caller retains ownership of the stream; the scale is copied.
     *
     * @param rl resource identifier retained as the archive's origin
     * @param stream stream positioned to supply the archive entries
     * @param modelScale finite, positive per-axis PMX-to-world scale
     * @throws IllegalArgumentException if a scale component is nonpositive or non-finite
     * @throws RuntimeException if an entry cannot be read
     */
    public ZipHelper(ResourceLocation rl, ZipInputStream stream, Vector3f modelScale) {
        this.entries = new HashMap<>();
        entryNameMap = new HashMap<>();
        entryTree = new HashMap<>();
        path = rl;
        this.modelScale = checkedScale(modelScale);
        ZipEntry entry;
        try {
            while ((entry = stream.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    byte[] entryData = stream.readAllBytes();
                    ByteBuffer buffer = ByteBuffer.allocate(entryData.length);
                    buffer.order(ByteOrder.nativeOrder());
                    buffer.put(entryData);
                    buffer.flip();
                    entries.put(entry, buffer);
                    entryNameMap.put(normalizeEntryName(entry.getName()), entry);
                }
                stream.closeEntry();
            }
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Copies the archive's per-axis PMX-to-world scale.
     *
     * @return a new vector; changing it does not change the archive scale
     */
    public Vector3f getModelScale() {
        return new Vector3f(modelScale);
    }

    private static Vector3f checkedScale(Vector3f scale) {
        Vector3f result = new Vector3f(Objects.requireNonNull(scale, "modelScale"));
        if (!result.isFinite() || result.x <= 0f || result.y <= 0f || result.z <= 0f) {
            throw new IllegalArgumentException("modelScale components must be finite and positive");
        }
        return result;
    }

    /**
     * Looks up a file member by its normalized archive name.
     *
     * @param entryName archive-relative member name
     * @return whether the name is indexed
     */
    public boolean hasEntry(String entryName) {
        return entryNameMap.containsKey(normalizeEntryName(entryName));
    }

    /**
     * Tests for an indexed entry object, without doing a name lookup.
     *
     * @param entry entry object from this archive
     * @return whether this entry is indexed
     */
    public boolean hasEntry(ZipEntry entry) {
        return entries.containsKey(entry);
    }

    /**
     * Counts the file entries retained in memory. Directory entries are excluded.
     *
     * @return number of indexed file entries
     */
    public int entryCount() {
        return entries.size();
    }

    /**
     * Looks up a shared entry buffer by normalized name without resetting its position.
     *
     * @param entryName archive-relative member name
     * @return the stored buffer, or {@code null} if absent
     */
    public @Nullable ByteBuffer getBuffer(String entryName) {
        ZipEntry entry = entryNameMap.get(normalizeEntryName(entryName));
        if (entry == null) return null;
        return entries.get(entry);
    }

    /**
     * Looks up the stored buffer for this exact archive entry.
     *
     * @param entry entry object from this archive
     * @return the shared buffer, or {@code null} if absent
     */
    public @Nullable ByteBuffer getBuffer(ZipEntry entry) {
        return entries.getOrDefault(entry, null);
    }

    /**
     * Looks up the buffer for a normalized name, without copying it or the fallback.
     *
     * @param entryName archive-relative member name
     * @param defaultValue value for a missing buffer, possibly {@code null}
     * @return the stored buffer, or the supplied fallback
     */
    public ByteBuffer getBufferOrDefault(String entryName, @Nullable ByteBuffer defaultValue) {
        ZipEntry entry = entryNameMap.get(normalizeEntryName(entryName));
        if (entry == null) return defaultValue;
        return entries.getOrDefault(entry, defaultValue);
    }

    /**
     * Selects buffers by testing normalized member names. No archive order is promised.
     *
     * @param namePredicate predicate over the normalized lookup keys
     * @return an unmodifiable result list containing the shared buffers
     */
    public List<ByteBuffer> searchForName(Predicate<String> namePredicate) {
        return entryNameMap.entrySet()
                .stream()
                .filter(e -> namePredicate.test(e.getKey()))
                .map(e -> entries.get(e.getValue()))
                .toList();
    }

    /**
     * Selects buffers by testing the archive's entry objects.
     *
     * @param entryPredicate predicate over file entries
     * @return an unmodifiable result list of shared buffers, in unspecified order
     */
    public List<ByteBuffer> searchFor(Predicate<ZipEntry> entryPredicate) {
        return entries.keySet().stream().filter(entryPredicate).map(entries::get).toList();
    }

    /**
     * Looks up a file member by name and pairs its stored buffer with the normalized key.
     *
     * @param entryName archive-relative member name
     * @return a resource referring to the indexed entry, or {@code null} if absent
     */
    public @Nullable ZipResource getResource(String entryName) {
        String normalized = normalizeEntryName(entryName);
        ZipEntry entry = entryNameMap.get(normalized);
        if (entry == null) return null;
        ByteBuffer buffer = entries.get(entry);
        if (buffer == null) return null;
        return new ZipResource(this, normalized, entry, buffer);
    }

    /**
     * Wraps an indexed entry using the original name from its ZIP metadata.
     *
     * @param entry entry object from this archive
     * @return a resource sharing that entry's buffer, or {@code null} if absent
     */
    public @Nullable ZipResource getResource(ZipEntry entry) {
        ByteBuffer buffer = entries.get(entry);
        if (buffer == null) return null;
        return new ZipResource(this, entry.getName(), entry, buffer);
    }

    /**
     * Looks up a resource by normalized name or returns the fallback unchanged.
     *
     * @param entryName archive-relative member name
     * @param defaultValue resource to return if absent, possibly {@code null}
     * @return a resource for the indexed entry, or the supplied fallback
     */
    public ZipResource getResourceOrDefault(String entryName, @Nullable ZipResource defaultValue) {
        String normalized = normalizeEntryName(entryName);
        ZipEntry entry = entryNameMap.get(normalized);
        if (entry == null) return defaultValue;
        ByteBuffer buffer = entries.get(entry);
        if (buffer == null) return defaultValue;
        return new ZipResource(this, normalized, entry, buffer);
    }

    /**
     * Forms the archive-relative key used for member lookup. For example,
     * {@code Textures/Skin.PNG} is indexed as {@code textures/skin.png}; both slash
     * styles are accepted.
     *
     * @param entryName member name as used in an archive or model reference
     * @return normalized lookup key, or an empty string for a null or blank input
     */
    public static String normalizeEntryName(String entryName) {
        if (entryName == null || entryName.isBlank()) return "";
        Deque<String> parts = new ArrayDeque<>();
        for (String part : entryName.replace('\\', '/').split("/+")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (part.equals("..")) {
                if (!parts.isEmpty()) parts.removeLast();
            } else {
                parts.addLast(part);
            }
        }
        return String.join("/", parts).toLowerCase(Locale.ROOT);
    }

    /**
     * Selects resources using normalized member names. Each result carries that key.
     *
     * @param namePredicate predicate over normalized lookup keys
     * @return unmodifiable list of matching resources in unspecified order
     */
    public List<ZipResource> searchNameForResource(Predicate<String> namePredicate) {
        return entryNameMap.entrySet()
                .stream()
                .filter(e -> namePredicate.test(e.getKey()))
                .map(e -> {
                    ZipEntry entry = e.getValue();
                    ByteBuffer buffer = entries.get(entry);
                    if (buffer == null) return null;
                    return new ZipResource(this, e.getKey(), entry, buffer);
                })
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * Selects resources by ZIP metadata, retaining each entry's original name.
     *
     * @param entryPredicate predicate over file entries
     * @return unmodifiable list of matching resources in unspecified order
     */
    public List<ZipResource> searchForResource(Predicate<ZipEntry> entryPredicate) {
        return entries.entrySet().stream()
                .filter(e -> entryPredicate.test(e.getKey()))
                .map(e -> new ZipResource(this, e.getKey().getName(), e.getKey(), e.getValue()))
                .toList();
    }

    /**
     * Reads a local model archive and closes the ZIP file it opens. The initial entry-name
     * decoding is UTF-8; a ZIP decoding failure can trigger fallback to legacy name encodings.
     *
     * @param filePath path to the local ZIP archive
     * @return an in-memory helper using the default scale
     * @throws Exception if the archive cannot be opened or read
     */
    public static ZipHelper fromFile(String filePath) throws Exception {
        ZipException utf8Failure;
        try {
            return readFile(filePath, StandardCharsets.UTF_8);
        } catch (ZipException e) {
            utf8Failure = e;
        }

        for (Charset charset : LEGACY_ZIP_CHARSETS) {
            try {
                return readFile(filePath, charset);
            } catch (ZipException e) {
                utf8Failure.addSuppressed(e);
            }
        }
        throw utf8Failure;
    }

    private static ZipHelper readFile(String filePath, Charset charset) throws Exception {
        try (ZipFile file = new ZipFile(filePath, charset)) {
            return new ZipHelper(file);
        }
    }

    /**
     * Loads a model archive from Minecraft's resource manager with the default scale.
     * The factory closes the stream it opens.
     *
     * @param manager resource manager used to find the archive
     * @param rl identifier of the ZIP resource
     * @return an in-memory helper, or {@code null} if the resource is absent or cannot be read
     * @throws Exception if an exception escapes the resource-manager lookup
     */
    public static @Nullable ZipHelper fromResource(ResourceManager manager, ResourceLocation rl) throws Exception {
        Optional<Resource> resource = manager.getResource(rl);
        if (resource.isEmpty()) return null;
        Resource res = resource.get();
        try (ZipInputStream zin = new ZipInputStream(res.open())) {
            return new ZipHelper(rl, zin);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Loads a supplied Minecraft resource at the default scale, closing the stream it opens.
     *
     * @param rl identifier retained as the archive origin
     * @param resource resource supplying the ZIP stream
     * @param charset charset for entry names without a UTF-8 flag, or {@code null} for UTF-8
     * @return an in-memory helper, or {@code null} if loading fails
     */
    public static @Nullable ZipHelper fromResource(ResourceLocation rl, Resource resource, @Nullable Charset charset) {
        return fromResource(rl, resource, charset, new Vector3f(ZipMeta.DEFAULT_MODEL_SCALE));
    }

    /**
     * Loads a supplied Minecraft resource with a copied model scale. Entry-name decoding
     * is separate from the encoding of the PMX model itself. The opened stream is closed.
     *
     * @param rl identifier retained as the archive origin
     * @param resource resource supplying the ZIP stream
     * @param charset charset for entry names without a UTF-8 flag, or {@code null} for UTF-8
     * @param modelScale finite, positive per-axis PMX-to-world scale
     * @return an in-memory helper, or {@code null} if loading or scale validation fails
     */
    public static @Nullable ZipHelper fromResource(ResourceLocation rl, Resource resource, @Nullable Charset charset,
                                                    Vector3f modelScale) {
        try (ZipInputStream zin = new ZipInputStream(resource.open(), charset == null ? StandardCharsets.UTF_8 : charset)) {
            return new ZipHelper(rl, zin, modelScale);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Releases the helper's cached entries and clears its name index. Later lookups
     * no longer find those entries. This does not close a caller-supplied ZIP handle.
     *
     * @throws Exception if releasing cached resources fails
     */
    @Override
    public void close() throws Exception {
        entries.forEach((k, v) -> {
            if (v.isDirect()) {
                MemoryUtil.memFree(v);
            }
        });
        entries.clear();
        entryNameMap.clear();
    }

    /**
     * Describes the archive origin and the current number of cached file entries.
     *
     * @return diagnostic description of this helper
     */
    @Override
    public String toString() {
        return "ZipHelper{" +
                "path=" + path.toString() +
                ", entryCount=" + entries.size() +
                '}';
    }
}

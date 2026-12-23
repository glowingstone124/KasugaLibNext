package cn.kycraft.lattice.resource.transformer.impl;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cn.kycraft.lattice.resource.model.LoadedResource;
import cn.kycraft.lattice.resource.model.SourceResource;
import cn.kycraft.lattice.resource.transformer.Transformer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Merges multiple JSON object resources, combining objects and appending arrays. */
public class JsonMergeTransformer implements Transformer {
    /** Creates a JSON merge transformer. */
    public JsonMergeTransformer() {}

    private static final int PRIORITY = 100;

    private static final Comparator<LoadedResource> SOURCE_ORDER = Comparator
            .comparing((LoadedResource r) -> normalizedPath(r.source() == null ? null : r.source().relativePath()))
            .thenComparing(r -> r.source() == null ? "" : r.source().category().getFolderName())
            .thenComparing(r -> r.source() == null ? "" : String.valueOf(r.source().namespace()))
            .thenComparing(r -> r.source() == null ? "" : normalizedPath(r.source().file().toPath().toAbsolutePath()));

    /** Returns the priority of the JSON merge stage. */
    @Override
    public int getPriority() {
        return PRIORITY;
    }

    /** Applies when multiple source files at one target are all JSON files. */
    @Override
    public boolean shouldTransform(Set<SourceResource> resources) {
        return resources.size() > 1
                && resources.stream().allMatch(r -> r.file().getName().toLowerCase(Locale.ROOT).endsWith(".json"));
    }

    /** Merges loaded JSON resources into one UTF-8 encoded resource. */
    @Override
    public Set<LoadedResource> transform(Set<LoadedResource> loadedResources) {
        List<LoadedResource> sorted = loadedResources.stream()
                .sorted(SOURCE_ORDER)
                .collect(Collectors.toList());

        JsonObject merged = new JsonObject();
        for (LoadedResource res : sorted) {
            String sourceName = res.source() != null ? res.source().file().getName() : "<unknown>";
            String json = new String(res.data(), StandardCharsets.UTF_8);
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            deepMerge(merged, obj, sourceName);
        }

        byte[] result = new GsonBuilder().setPrettyPrinting().create()
                .toJson(canonicalize(merged))
                .getBytes(StandardCharsets.UTF_8);
        return Set.of(new LoadedResource(null, result));
    }

    private void deepMerge(JsonObject target, JsonObject source, String sourceName) {
        for (Map.Entry<String, JsonElement> entry : source.entrySet()) {
            String key = entry.getKey();
            JsonElement value = entry.getValue();
            if (target.has(key)) {
                JsonElement existing = target.get(key);
                if (existing.isJsonObject() && value.isJsonObject()) {
                    deepMerge(existing.getAsJsonObject(), value.getAsJsonObject(), sourceName);
                } else if (existing.isJsonArray() && value.isJsonArray()) {
                    JsonArray merged = new JsonArray();
                    merged.addAll(existing.getAsJsonArray());
                    merged.addAll(value.getAsJsonArray());
                    target.add(key, merged);
                } else {
                    System.out.printf("[WARN] JSON primitive conflict: key \"%s\" from \"%s\", overwriting previous value%n",
                            key, sourceName);
                    target.add(key, value);
                }
            } else {
                target.add(key, value);
            }
        }
    }

    private static JsonElement canonicalize(JsonElement element) {
        if (element.isJsonObject()) {
            JsonObject source = element.getAsJsonObject();
            List<String> keys = new ArrayList<>(source.keySet());
            Collections.sort(keys);
            JsonObject sorted = new JsonObject();
            for (String key : keys) {
                sorted.add(key, canonicalize(source.get(key)));
            }
            return sorted;
        }
        if (element.isJsonArray()) {
            JsonArray sorted = new JsonArray();
            for (JsonElement item : element.getAsJsonArray()) {
                sorted.add(canonicalize(item));
            }
            return sorted;
        }
        return element;
    }

    private static String normalizedPath(Path path) {
        if (path == null) return "";
        return path.normalize().toString().replace('\\', '/');
    }
}

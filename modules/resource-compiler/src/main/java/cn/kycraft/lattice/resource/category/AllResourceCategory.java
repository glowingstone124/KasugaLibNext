package cn.kycraft.lattice.resource.category;

import cn.kycraft.lattice.resource.category.impl.SimpleResourceCategory;
import cn.kycraft.lattice.resource.transformer.impl.JsonMergeTransformer;

import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Built-in resource categories and their target-path mappings. */
public class AllResourceCategory {
    /** Creates the built-in category registry holder. */
    public AllResourceCategory() {}

    private static final Map<String, ResourceCategory> CATEGORIES;

    static {
        Map<String, ResourceCategory> map = new LinkedHashMap<>();
        JsonMergeTransformer jsonMerge = new JsonMergeTransformer();

        // assets-namespaced categories
        register(map, new SimpleResourceCategory("blockstates",
                (ns, p) -> Path.of("assets", ns, "blockstates").resolve(p)));
        register(map, new SimpleResourceCategory("lang",
                (ns, p) -> Path.of("assets", ns, "lang").resolve(p), jsonMerge));
        register(map, new SimpleResourceCategory("models",
                (ns, p) -> Path.of("assets", ns, "models").resolve(p)));
        register(map, new SimpleResourceCategory("sounds",
                (ns, p) -> Path.of("assets", ns, "sounds").resolve(p)));
        register(map, new SimpleResourceCategory("textures",
                (ns, p) -> Path.of("assets", ns, "textures").resolve(p)));

        // data-namespaced categories
        register(map, new SimpleResourceCategory("recipes",
                (ns, p) -> Path.of("data", ns, "recipes").resolve(p)));
        register(map, new SimpleResourceCategory("tags",
                (ns, p) -> Path.of("data", ns, "tags").resolve(p), jsonMerge));
        register(map, new SimpleResourceCategory("loots",
                (ns, p) -> Path.of("data", ns, "loot_tables").resolve(p)));

        // generic passthrough categories
        register(map, new SimpleResourceCategory("data",
                (ns, p) -> Path.of("data").resolve(p), jsonMerge));
        register(map, new SimpleResourceCategory("assets",
                (ns, p) -> Path.of("assets").resolve(p), jsonMerge));
        register(map, new SimpleResourceCategory("scripts",
                (ns, p) -> Path.of("scripts").resolve(p)));

        CATEGORIES = Collections.unmodifiableMap(map);
    }

    private static void register(Map<String, ResourceCategory> map, ResourceCategory category) {
        map.put(category.getFolderName(), category);
    }

    /**
     * Finds a category by its module folder name.
     *
     * @param folderName first-level folder under a module root
     * @return the category, or {@code null} when no built-in category matches
     */
    public static ResourceCategory get(String folderName) {
        return CATEGORIES.get(folderName);
    }

    /**
     * Returns every built-in category keyed by folder name.
     *
     * @return an immutable category map
     */
    public static Map<String, ResourceCategory> getAll() {
        return CATEGORIES;
    }
}

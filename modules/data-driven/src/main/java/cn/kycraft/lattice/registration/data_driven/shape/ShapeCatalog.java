package cn.kycraft.lattice.registration.data_driven.shape;

import cn.kycraft.lattice.geometry.Shape;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable result of compiling a complete shape definition domain.
 */
public final class ShapeCatalog {
    private final Map<String, Entry> entries;

    /**
     * Creates an immutable shape catalog.
     *
     * @param entries compiled shapes keyed by id
     */
    public ShapeCatalog(Map<String, Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        this.entries = Collections.unmodifiableMap(new LinkedHashMap<>(entries));
    }

    /**
     * Returns a compiled shape by id.
     *
     * @param id shape id
     * @return compiled shape, or {@code null} when absent
     */
    public Shape get(String id) {
        Entry entry = entries.get(id);
        return entry == null ? null : entry.shape();
    }

    /**
     * Returns the complete catalog entry by id.
     *
     * @param id shape id
     * @return catalog entry, or {@code null} when absent
     */
    public Entry entry(String id) {
        return entries.get(id);
    }

    /**
     * Tests whether a shape id is present.
     *
     * @param id shape id
     * @return whether the catalog contains the id
     */
    public boolean contains(String id) {
        return entries.containsKey(id);
    }

    /**
     * Returns all entries in insertion order.
     *
     * @return immutable entry map
     */
    public Map<String, Entry> entries() {
        return entries;
    }

    /**
     * One compiled shape and the output node selected for it.
     *
     * @param id shape id
     * @param output selected output node
     * @param shape compiled geometry
     */
    public record Entry(String id, String output, Shape shape) {
        /** Validates a compiled catalog entry. */
        public Entry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(output, "output");
            Objects.requireNonNull(shape, "shape");
        }
    }
}

package cn.kycraft.lattice.structure;

import org.jetbrains.annotations.NotNull;

import java.util.*;

/**
 * Associates each key with a set of values and exposes all values as one iterable view.
 *
 * @param <K> key type
 * @param <V> value type
 */
public class MapSet<K, V> implements Iterable<V> {
    private Map<K, Set<V>> map = new HashMap<>();

    /** Creates an empty key-to-set mapping. */
    public MapSet() {}

    /**
     * Adds a value to the set associated with {@code key}.
     *
     * @param key key associated with the value
     * @param value value to add
     */
    public void put(K key, V value) {
        map.computeIfAbsent(key, k -> new HashSet<>()).add(value);
    }

    /**
     * Returns the values associated with {@code key}.
     *
     * @param key key whose values are requested
     * @return the stored set, or an immutable empty set when the key is absent
     */
    public Set<V> get(K key) {
        return map.getOrDefault(key, Collections.emptySet());
    }

    /**
     * Iterates over each value in every key's set.
     *
     * @return an iterator over the current values
     */
    @NotNull
    @Override
    public Iterator<V> iterator() {
        return map.values().stream()
                .flatMap(Set::stream)
                .iterator();
    }
}

package cn.kycraft.lattice.registration.minecraft.block.shape;

import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

import java.util.Collections;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Value key for one block-state variant. Only serialized property names and values participate, so block identity comes from the surrounding plan.
 *
 * @param values property names mapped to their serialized values
 */
public record BlockStateKey(Map<String, String> values) implements Comparable<BlockStateKey> {
    /**
     * Copies the entries into an unmodifiable map sorted by property name.
     *
     * @param values property names and their serialized values
     * @throws NullPointerException if the map contains a null name or value, or is null
     * @throws IllegalArgumentException if a name or value is empty, or an input name appears twice
     */
    public BlockStateKey {
        Objects.requireNonNull(values, "values");
        TreeMap<String, String> copy = new TreeMap<>();
        for (Map.Entry<String, String> entry : values.entrySet()) {
            String name = Objects.requireNonNull(entry.getKey(), "property name");
            String value = Objects.requireNonNull(entry.getValue(), "property value");
            if (name.isEmpty() || value.isEmpty()) {
                throw new IllegalArgumentException("Block-state property names and values must not be empty");
            }
            if (copy.putIfAbsent(name, value) != null) {
                throw new IllegalArgumentException("Duplicate block-state property '" + name + "'");
            }
        }
        values = Collections.unmodifiableMap(copy);
    }

    /**
     * Builds a value key from all properties of a state using each property's own serialized value name.
     *
     * @param state state to identify
     * @return independent key containing its property values
     * @throws NullPointerException if the state is null
     */
    public static BlockStateKey of(BlockState state) {
        Objects.requireNonNull(state, "state");
        TreeMap<String, String> values = new TreeMap<>();
        for (Map.Entry<Property<?>, Comparable<?>> entry : state.getValues().entrySet()) {
            values.put(entry.getKey().getName(), propertyValue(entry.getKey(), entry.getValue()));
        }
        return new BlockStateKey(values);
    }

    /**
     * Compares sorted property name/value pairs lexicographically, then places a shorter equal-prefix key first.
     *
     * @param other key to compare against
     * @return negative, zero or positive according to this ordering
     * @throws NullPointerException if the other key is null
     */
    @Override
    public int compareTo(BlockStateKey other) {
        Objects.requireNonNull(other, "other");
        Iterator<Map.Entry<String, String>> left = values.entrySet().iterator();
        Iterator<Map.Entry<String, String>> right = other.values.entrySet().iterator();
        while (left.hasNext() && right.hasNext()) {
            Map.Entry<String, String> leftEntry = left.next();
            Map.Entry<String, String> rightEntry = right.next();
            int name = leftEntry.getKey().compareTo(rightEntry.getKey());
            if (name != 0) return name;
            int value = leftEntry.getValue().compareTo(rightEntry.getValue());
            if (value != 0) return value;
        }
        return Boolean.compare(left.hasNext(), right.hasNext());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static String propertyValue(Property<?> property, Comparable<?> value) {
        return ((Property) property).getName((Comparable) value);
    }
}

package cn.kycraft.lattice.rendering.effect.post.graph;

import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Per-execution state shared by a graph's preparation step and passes. */
public final class PostProcessGraphFrame {
    private final Map<ResourceLocation, Object> values = new HashMap<>();

    /**
     * Stores a value for this graph execution, replacing any value already at the key.
     * @param key key shared by the writer and consuming passes
     * @param value non-null value to store
     * @param <T> value type
     * @return this frame
     */
    public <T> PostProcessGraphFrame put(ResourceLocation key, T value) {
        values.put(Objects.requireNonNull(key, "key"), Objects.requireNonNull(value, "value"));
        return this;
    }

    /**
     * Looks up a value using the requested runtime type.
     * @param key key to look up
     * @param type runtime type required of a stored value
     * @param <T> requested type
     * @return an empty optional when no value was stored, otherwise the typed value
     * @throws IllegalStateException if the stored value does not match the requested type
     */
    public <T> Optional<T> find(ResourceLocation key, Class<T> type) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(type, "type");
        Object value = values.get(key);
        if (value == null) return Optional.empty();
        if (!type.isInstance(value)) {
            throw new IllegalStateException("Graph frame value " + key + " is not a " + type.getName());
        }
        return Optional.of(type.cast(value));
    }

    /**
     * Reads a frame value required by the current pass.
     * @param key key to look up
     * @param type runtime type required of the stored value
     * @param <T> requested type
     * @return the stored value cast to the requested type
     * @throws IllegalStateException if the key is absent or the value has a different type
     */
    public <T> T require(ResourceLocation key, Class<T> type) {
        return find(key, type).orElseThrow(() ->
                new IllegalStateException("Missing graph frame value: " + key));
    }
}

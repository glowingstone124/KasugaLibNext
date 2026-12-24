package cn.kycraft.lattice.rendering.models.uml.dynamic.multiplexer;

import java.util.HashMap;
import java.util.Map;

/**
 * Per-context extension values for multiplexer guards. Typed {@link Key} channels and raw string channels have independent maps. Use a consistent value type for each typed channel name: keys compare by their record name, and the type parameter is erased at runtime.
 */
public final class Blackboard {

    /**
     * Names a typed channel. Two keys with equal names address the same typed entry.
     *
     * @param <T> expected value type for the channel
     * @param name channel identifier
     */
    public record Key<T>(String name) {
        /**
         * Creates a key for a named typed channel.
         *
         * @param <T> value type
         * @param name channel identifier
         * @return key for the channel
         */
        public static <T> Key<T> of(String name) {
            return new Key<>(name);
        }
    }

    private final Map<Key<?>, Object> typed = new HashMap<>();
    private final Map<String, Object> raw = new HashMap<>();

    /**
     * Creates an empty, mutable blackboard with independent typed and raw channels.
     */
    public Blackboard() {}

    /**
     * Creates an empty board for one context.
     *
     * @return a new mutable blackboard
     */
    public static Blackboard empty() {
        return new Blackboard();
    }

    //region typed

    /**
     * Sets the typed channel value; a null value still leaves the channel present.
     *
     * @param <T> value type
     * @param key typed channel
     * @param value replacement value
     */
    public <T> void put(Key<T> key, T value) {
        typed.put(key, value);
    }

    /**
     * Reads a typed channel using the type carried by its key.
     *
     * @param <T> expected value type
     * @param key typed channel
     * @return stored value, or {@code null} for an absent or null-valued channel
     */
    @SuppressWarnings("unchecked")
    public <T> T get(Key<T> key) {
        return (T) typed.get(key);
    }

    /**
     * Reads a typed channel, substituting the default when the stored value is null or absent.
     *
     * @param <T> value type
     * @param key typed channel
     * @param defaultValue fallback value
     * @return channel value or the fallback
     */
    public <T> T getOrDefault(Key<T> key, T defaultValue) {
        T value = get(key);
        return value == null ? defaultValue : value;
    }

    /**
     * Checks membership of the typed channel, including present null values.
     *
     * @param key typed channel
     * @return whether a value has been registered for this key
     */
    public boolean has(Key<?> key) {
        return typed.containsKey(key);
    }

    /**
     * Removes a typed entry and returns its former value.
     *
     * @param <T> value type
     * @param key typed channel
     * @return previous value, or {@code null} if absent or previously null
     */
    @SuppressWarnings("unchecked")
    public <T> T remove(Key<T> key) {
        return (T) typed.remove(key);
    }

    //endregion

    //region raw (string-named — JSON / scripts / dynamic)

    /**
     * Sets a raw entry independently of any typed channel of the same name.
     *
     * @param name raw channel name
     * @param value replacement value, which may be null
     */
    public void put(String name, Object value) {
        raw.put(name, value);
    }

    /**
     * Reads a raw channel by name.
     *
     * @param name raw channel name
     * @return stored value, or {@code null} if absent or null-valued
     */
    public Object get(String name) {
        return raw.get(name);
    }

    /**
     * Reads a raw channel and checks its runtime type using {@link Class#cast(Object)}.
     *
     * @param <T> requested type
     * @param name raw channel name
     * @param type expected class
     * @return value cast to the requested type, or {@code null} for an absent or null-valued channel
     * @throws ClassCastException if the stored value is not an instance of the requested type
     */
    public <T> T get(String name, Class<T> type) {
        return type.cast(raw.get(name));
    }

    /**
     * Checks membership of the raw channel, including present null values.
     *
     * @param name raw channel name
     * @return whether the key is present
     */
    public boolean has(String name) {
        return raw.containsKey(name);
    }

    /**
     * Removes a raw channel by name.
     *
     * @param name raw channel name
     * @return previous value, or {@code null} if absent or previously null
     */
    public Object remove(String name) {
        return raw.remove(name);
    }

    //endregion

    /**
     * Clears both channel maps on this board.
     */
    public void clear() {
        typed.clear();
        raw.clear();
    }
}

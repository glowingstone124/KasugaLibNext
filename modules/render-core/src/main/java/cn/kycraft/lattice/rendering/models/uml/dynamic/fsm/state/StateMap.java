package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.state;

import java.util.Optional;
import java.util.Set;

/**
 * Read-only access to typed animation values by variable id. Use {@link #get} to include declaration defaults, or {@link #getOptional} to distinguish a stored value from an absent one.
 */
public interface StateMap {

    /**
     * Reads an explicit value, falling back to the supplied declaration's default.
     * @param <T> requested value type
     * @param var typed key, which supplies the default
     * @return the explicit value, or the default when absent
     */
    <T> T get(StateVar<? extends T> var);

    /**
     * Reads only an explicit value, even when it happens to equal the default.
     * @param <T> requested value type
     * @param var typed key
     * @return the stored value, or an empty optional when absent
     */
    <T> Optional<T> getOptional(StateVar<? extends T> var);

    /**
     * Tests whether the variable has an explicitly stored value.
     * @param var key whose id is tested
     * @return whether the store contains the id
     */
    boolean has(StateVar<?> var);

    /**
     * Lists the declarations represented by explicit values.
     * @return keys of the stored entries
     */
    Set<StateVar<?>> keySet();

    /**
     * Reads and unboxes the boolean returned by {@link #get}.
     * @param var typed key to read
     * @return the stored boolean, or the declaration's default
     */
    default boolean getBool(StateVar<Boolean> var) {
        return get(var);
    }

    /**
     * Reads and unboxes the integer returned by {@link #get}.
     * @param var typed key to read
     * @return the stored integer, or the declaration's default
     */
    default int getInt(StateVar<Integer> var) {
        return get(var);
    }

    /**
     * Reads and unboxes the float returned by {@link #get}.
     * @param var typed key to read
     * @return the stored float, or the declaration's default
     */
    default float getFloat(StateVar<Float> var) {
        return get(var);
    }

    /**
     * Reads a string using {@link #get}.
     * @param var typed key to read
     * @return the stored string, or the declaration's default
     */
    default String getString(StateVar<String> var) {
        return get(var);
    }
}

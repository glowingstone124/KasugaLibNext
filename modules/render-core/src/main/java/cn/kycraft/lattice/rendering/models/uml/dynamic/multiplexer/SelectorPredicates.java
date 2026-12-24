package cn.kycraft.lattice.rendering.models.uml.dynamic.multiplexer;

import cn.kycraft.lattice.rendering.models.uml.dynamic.multiplexer.Blackboard;

import java.util.Objects;
import java.util.function.Predicate;

/** Static factories for common {@link Context} predicates. */
public final class SelectorPredicates {

    private SelectorPredicates() {}

    /**
     * Creates a guard that accepts every input.
     *
     * @param <C> input context type
     * @return always-true guard
     */
    public static <C extends Context> Predicate<C> always() {
        return c -> true;
    }

    /**
     * Creates a guard for an exact string property value.
     *
     * @param <C> input context type
     * @param name property to read
     * @param value non-null expected value
     * @return guard testing the named property with {@link String#equals(Object)}
     */
    public static <C extends Context> Predicate<C> propertyIs(String name, String value) {
        return context -> value.equals(context.property(name));
    }

    /**
     * Creates a guard that accepts an explicitly true typed flag.
     *
     * @param <C> input context type
     * @param key Boolean channel to read
     * @return guard that returns false for missing and false flags
     */
    public static <C extends Context> Predicate<C> dataFlag(Blackboard.Key<Boolean> key) {
        return context -> Boolean.TRUE.equals(context.data().get(key));
    }

    /**
     * Creates a null-safe equality guard for the typed channel.
     *
     * @param <C> input context type
     * @param <T> channel value type
     * @param key typed channel
     * @param expected comparison value; null also matches an absent channel
     * @return guard comparing the channel value with the expected value
     */
    public static <C extends Context, T> Predicate<C> dataEquals(Blackboard.Key<T> key, T expected) {
        return context -> Objects.equals(expected, context.data().get(key));
    }

    /**
     * Creates a null-safe equality guard for the raw string-keyed channel.
     *
     * @param <C> input context type
     * @param name raw channel name
     * @param expected comparison value; null also matches an absent channel
     * @return guard comparing the raw value with the expected value
     */
    public static <C extends Context> Predicate<C> rawEquals(String name, Object expected) {
        return context -> Objects.equals(expected, context.data().get(name));
    }
}

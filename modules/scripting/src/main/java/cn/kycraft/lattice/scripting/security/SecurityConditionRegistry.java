package cn.kycraft.lattice.scripting.security;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** Registry of reusable security condition instances. */
public class SecurityConditionRegistry {

    private final Map<Class<? extends SecurityCheckCondition>, SecurityCheckCondition> conditions = new ConcurrentHashMap<>();

    /** Creates an empty security condition registry. */
    public SecurityConditionRegistry() {}

    /**
     * Registers a condition instance by its type.
     *
     * @param type the condition type
     * @param instance the condition instance
     * @param <T> the condition type
     */
    public <T extends SecurityCheckCondition> void register(Class<T> type, T instance) {
        conditions.put(type, instance);
    }

    /**
     * Returns a condition instance by type.
     *
     * @param type the condition type
     * @return the registered instance, or {@code null}
     */
    public SecurityCheckCondition get(Class<? extends SecurityCheckCondition> type) {
        return conditions.get(type);
    }

    /**
     * Tests whether a condition type is registered.
     *
     * @param type the condition type
     * @return whether the type is registered
     */
    public boolean has(Class<? extends SecurityCheckCondition> type) {
        return conditions.containsKey(type);
    }

    /**
     * Returns the registered condition types.
     *
     * @return a snapshot of registered types
     */
    public Set<Class<? extends SecurityCheckCondition>> keys() {
        return Set.copyOf(conditions.keySet());
    }

    /** Removes all registered conditions. */
    public void clear() {
        conditions.clear();
    }
}

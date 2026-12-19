package cn.kycraft.lattice.registration.data_driven.reload;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Process-wide registry of reload handlers, keyed by {@link ReloadHandler#typeName()}.
 *
 * <p>The reload orchestrator uses registration order when dispatching and registering
 * entries. Register dependent handlers in the order they should run, for example state
 * machines before clips. Replacing a handler keeps its original position.
 *
 * <p>Configure the registry during startup, before a reload begins.
 */
public final class ReloadHandlerRegistry {

    private static final Map<String, ReloadHandler<?>> HANDLERS = new LinkedHashMap<>();

    /**
     * Registers a handler under its {@link ReloadHandler#typeName()}. A second registration for the
     * same type name replaces the first while keeping its position in iteration order.
     *
     * @param handler the handler to register; {@code null} is ignored
     */
    public static void register(ReloadHandler<?> handler) {
        if (handler == null) {
            return;
        }
        HANDLERS.put(handler.typeName(), handler);
    }

    /**
     * Looks up a handler by its exact type name.
     *
     * @param typeName the top-level reload content type
     * @return the registered handler, or {@code null} if the name is unknown
     */
    public static ReloadHandler<?> get(String typeName) {
        return HANDLERS.get(typeName);
    }

    /**
     * Lists the handlers in registration order.
     *
     * @return a live, unmodifiable view that reflects registration and test resets
     */
    public static Collection<ReloadHandler<?>> all() {
        return Collections.unmodifiableCollection(HANDLERS.values());
    }

    /**
     * Resets the process-wide table to an empty state between tests that register fixture handlers.
     */
    public static void clearForTest() {
        HANDLERS.clear();
    }

    private ReloadHandlerRegistry() {}
}

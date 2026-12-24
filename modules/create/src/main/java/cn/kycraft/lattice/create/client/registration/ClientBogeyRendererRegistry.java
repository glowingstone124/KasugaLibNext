package cn.kycraft.lattice.create.client.registration;

import com.simibubi.create.content.trains.bogey.BogeyRenderer;
import com.simibubi.create.content.trains.bogey.BogeyVisualizer;
import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.create.CreateModBeans;
import cn.kycraft.lattice.create.registration.bogey.BogeyRendererHandle;
import cn.kycraft.lattice.inject.class_loader.BeanOnlyIn;

import java.util.Optional;
import java.util.WeakHashMap;
import java.util.function.Supplier;

/**
 * Client-side lookup of Create bogey renderers by registration handle.
 * The registry holds its keys weakly; keep the registered handle reachable for as
 * long as its definition should remain available.
 */
@Context
@CreateModBeans
@BeanOnlyIn.Client
public final class ClientBogeyRendererRegistry {
    /**
     * Rendering components registered for one bogey handle.
     *
     * @param renderer factory for the Create bogey renderer, stored without invoking it
     * @param visualizer Create visualizer associated with the renderer
     */
    public record Definition(
            Supplier<? extends BogeyRenderer> renderer,
            BogeyVisualizer visualizer
    ) {
    }

    private final WeakHashMap<BogeyRendererHandle, Definition> renderers = new WeakHashMap<>();

    /**
     * Stores the rendering components under the supplied handle.
     *
     * @param handle key used to look up the rendering components
     * @param renderer factory for the bogey renderer
     * @param visualizer visualizer paired with the renderer
     * @throws IllegalStateException if an equal key already has a definition; the existing definition is retained
     */
    public void register(
            BogeyRendererHandle handle,
            Supplier<? extends BogeyRenderer> renderer,
            BogeyVisualizer visualizer
    ) {
        synchronized (renderers) {
            Definition previous = renderers.putIfAbsent(handle, new Definition(renderer, visualizer));
            if (previous != null) {
                throw new IllegalStateException("Duplicate client bogey renderer: " + handle.id());
            }
        }
    }

    /**
     * Looks up the definition for the supplied handle.
     *
     * @param handle key used for lookup
     * @return the current definition, or an empty optional if the key has no entry
     */
    public Optional<Definition> get(BogeyRendererHandle handle) {
        synchronized (renderers) {
            return Optional.ofNullable(renderers.get(handle));
        }
    }

    /**
     * Removes the definition for the supplied handle if present.
     *
     * @param handle key whose definition should be removed
     */
    public void remove(BogeyRendererHandle handle) {
        synchronized (renderers) {
            renderers.remove(handle);
        }
    }

    /** Clears all registered definitions. */
    public void clear() {
        synchronized (renderers) {
            renderers.clear();
        }
    }
}

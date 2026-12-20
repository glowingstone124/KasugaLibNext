package cn.kycraft.lattice.rendering.models.uml.framework.render;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;

import java.util.Map;

/**
 * Render-thread-owned mount registry and draw submission. add prepares a new
 * context before publishing it; a preparation failure leaves the old mount
 * intact. Replacement/removal releases the old context, never the model instance.
 * The registry view is read-only. close retires all mounts, attempting every
 * release and reporting failures, and prevents new mounts/render submissions.
 *
 * @param <A> adapter used to construct a mount
 * @param <C> render context for one mount
 * @param <Q> host frame data received by draw submissions
 */
public interface RenderBackend<A, C extends RenderContext<?, Q, ?>, Q> extends AutoCloseable {
    /**
     * Mounts the instance at the key, preparing a replacement before publishing it.
     * @param key caller-owned mount identifier
     * @param adapter geometry adapter used for the mount
     * @param instance model instance whose lifetime remains with the caller
     */
    void add(Object key, A adapter, ModelInstance instance);
    /**
     * Checks whether a mount is registered at the key.
     * @param key mount identifier
     * @return whether a context is registered for the key
     */
    boolean contains(Object key);
    /**
     * Removes the mount and releases its render context.
     * @param key mount identifier
     * @return whether the call removed a mount
     */
    boolean remove(Object key);
    /**
     * Exposes the registered render contexts for inspection on the owning render thread.
     * @return a read-only map keyed by mount identifier
     */
    Map<Object, C> getRenderingObjects();
    /**
     * Submits one context for the given host frame.
     * @param renderable render context to draw
     * @param context host frame data
     */
    void render(C renderable, Q context);
    /**
     * Submits the mounted objects for the given host frame.
     * @param context host frame data
     */
    void renderAllObjects(Q context);
    /**
     * Reports whether this backend has begun closing.
     * @return whether the backend is closed to new mounts and frame submissions
     */
    boolean isClosed();
}

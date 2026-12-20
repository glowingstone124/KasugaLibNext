package cn.kycraft.lattice.rendering.models.uml.framework.render;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;

/**
 * Render-thread-owned state for one mounted model instance. The context owns
 * its cached render resource; the model instance remains owned by its caller.
 * The backend samples and uploads the pose independently of resource lookup.
 * Closing is idempotent and releases the cached resource when it implements
 * {@link AutoCloseable}.
 *
 * @param <R> type of the cached render resource
 * @param <Q> type of the backend's per-draw input
 * @param <E> type of the host transform or other draw metadata
 */
public interface RenderContext<R, Q, E> extends AutoCloseable {
    /**
     * Returns the instance associated with this mount.
     *
     * @return the mounted model instance
     */
    ModelInstance getModelInstance();

    /**
     * Reports whether the mount is enabled for drawing. The backend can still
     * skip an enabled mount when it is closed, culled, or not scheduled.
     *
     * @return whether drawing is enabled for this mount
     */
    boolean isRender();

    /**
     * Changes the mount's visibility gate independently of resource lifetime.
     *
     * @param render whether the backend may draw this mount
     */
    void setRender(boolean render);

    /**
     * Reports whether the mount's render state has been retired.
     *
     * @return whether this context is closed
     */
    boolean isClosed();

    /**
     * Obtains the mount's render resource, creating and caching it on the
     * first successful lookup. The returned resource is owned by this context.
     *
     * @return the non-null render resource for the mounted instance
     * @throws IllegalStateException if this context is closed
     */
    R apply();

    /**
     * Resolves host draw metadata from the supplied input without obtaining
     * the cached render resource. The backend may call this again after
     * sampling a new pose for the same frame.
     *
     * @param context the backend's current draw input
     * @return the host transform or other metadata for the draw
     */
    E beforeRender(Q context);
}

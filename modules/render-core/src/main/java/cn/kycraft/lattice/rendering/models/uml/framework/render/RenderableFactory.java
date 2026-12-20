package cn.kycraft.lattice.rendering.models.uml.framework.render;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;

/**
 * Creates a non-null render resource for one model instance on the owning render
 * thread. The receiving context owns the result and closes it if AutoCloseable;
 * it does not own the model instance or the backend services used by the factory.
 *
 * @param <R> type of resource owned by the receiving context
 */
@FunctionalInterface
public interface RenderableFactory<R> {
    /**
     * Allocates the render resource for a model on the owning render thread.
     * @param instance model instance borrowed by the factory
     * @return the non-null resource transferred to the receiving context
     */
    R createRenderable(ModelInstance instance);
}

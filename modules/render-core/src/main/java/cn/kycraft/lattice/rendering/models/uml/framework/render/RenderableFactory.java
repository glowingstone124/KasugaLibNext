package cn.kycraft.lattice.rendering.models.uml.framework.render;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;

/**
 * Creates a non-null render resource for one model instance on the owning render
 * thread. The receiving context owns the result and closes it if AutoCloseable;
 * it does not own the model instance or the backend services used by the factory.
 *
 * @param <R> resource type owned by the receiving render context
 */
@FunctionalInterface
public interface RenderableFactory<R> {
    /**
     * Creates the render resource for the borrowed model instance on the owning render thread.
     *
     * @param instance source model instance, which remains owned by its caller
     * @return non-null render resource transferred to the receiving context
     */
    R createRenderable(ModelInstance instance);
}

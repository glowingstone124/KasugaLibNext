package cn.kycraft.lattice.rendering.models.uml.dynamic;

/**
 * A root transform driver that can continue on a replacement model instance, for example after
 * resource reload. Rebind the same driver to keep its driver-managed state while changing the
 * model that receives samples.
 */
public interface RebindableRootTransformDriver extends RootTransformDriver {

    /**
     * Retargets future root samples to a replacement model with an available root slot.
     * Update the reported {@link #owner() owner} to the replacement when using instance
     * ownership. The implementation can install itself on the replacement, or the host can
     * install it through {@link ModelInstance#setRootTransformDriver(RootTransformDriver)}
     * after this call.
     *
     * <p>Release old model links by instance identity: a later
     * {@link #detach(ModelInstance) detach} of the previous instance should leave the new
     * target available for sampling.</p>
     *
     * @param fresh replacement model instance that will receive this driver's root samples
     */
    void rebind(ModelInstance fresh);
}

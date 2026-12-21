package cn.kycraft.lattice.rendering.models.uml.dynamic;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3dc;

/**
 * Render-frame writer for a model instance's root transform.
 *
 * <p>Publish logical root state on the host tick thread and compose it for the current frame
 * in {@link #sampleRoot(float)}. Use the independent {@link PoseDriver} for bone, morph,
 * material and IK channels. The model's separate-driver sampling path evaluates the root
 * before the internal pose.</p>
 */
public interface RootTransformDriver extends AutoCloseable {

    /**
     * Reports the instance this driver is reserved for. A non-null owner restricts installation
     * to that instance.
     *
     * @return the owner, or {@code null} when the driver declares no owner; the default returns {@code null}
     * @see ModelInstance#setRootTransformDriver(RootTransformDriver)
     */
    default @Nullable ModelInstance owner() {
        return null;
    }

    /**
     * Samples the published root state at the given interpolation fraction and writes the
     * model root for this frame. Keep logical time and the internal animation pose unchanged.
     *
     * @param partialTick finite frame interpolation fraction provided by the host
     */
    void sampleRoot(float partialTick);

    /**
     * Supplies a lighting probe when light should be sampled away from the visual root.
     *
     * @return the probe in world coordinates, or {@code null} to use the normal root-position
     *         behavior; the default returns {@code null}
     */
    default @Nullable Vector3dc worldLightPosition() {
        return null;
    }

    /**
     * Releases links to one instance when the model removes or replaces this driver, or
     * when the model closes. Use this hook for model-specific cleanup and {@link #close()}
     * for the driver's own lifetime.
     *
     * @param instance instance releasing this driver
     */
    default void detach(ModelInstance instance) {
    }

    /**
     * Releases the driver's own resources at the end of its lifetime. The caller may close
     * an owned driver separately from removing it from a model.
     */
    @Override
    default void close() {
    }
}

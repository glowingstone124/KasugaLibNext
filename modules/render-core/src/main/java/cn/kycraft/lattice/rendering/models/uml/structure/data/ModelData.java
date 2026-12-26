package cn.kycraft.lattice.rendering.models.uml.structure.data;

/**
 * Format-specific metadata and hooks for the shared model and each live instance.
 * Skeleton and model hooks run during asset construction; the instance hook runs for
 * each independently constructed instance. Implementations may override just the
 * lifecycle stages they require.
 */
public interface ModelData {

    /**
     * Describes the primitive topology supplied by this format's model data.
     *
     * @return true if the format describes its meshes as triangles
     */
    boolean isMeshTriangles();

    /**
     * Configures the shared skeleton during model construction, before the model's render
     * meshes and vertex indices are prepared. The default hook leaves it unchanged.
     *
     * @param skeleton newly supplied shared skeleton definition
     */
    default void configureSkeleton(cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton skeleton) {}

    /**
     * Configures a shared model after its render-mesh snapshot, morph registry and reverse
     * vertex indices have been built. Implementations can install the format's shared
     * animation metadata here.
     *
     * @param model newly initialized model definition
     */
    default void configureModel(cn.kycraft.lattice.rendering.models.uml.structure.Model model) {}

    /**
     * Installs format-specific state after an instance's skeleton and tick loop exist.
     * The instance constructor attempts cleanup and propagates a runtime failure from this hook.
     *
     * @param instance live model instance being initialized
     */
    default void configureInstance(cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance instance) {}
}

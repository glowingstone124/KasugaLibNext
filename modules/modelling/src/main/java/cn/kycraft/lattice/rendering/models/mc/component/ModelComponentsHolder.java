package cn.kycraft.lattice.rendering.models.mc.component;

import cn.kycraft.lattice.rendering.models.mc.dynamic.ModelLightRuntime;
import cn.kycraft.lattice.rendering.models.mc.dynamic.ModelParticleRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelData;
import cn.kycraft.lattice.rendering.models.uml.structure.data.ModelInstanceData;

/** Model data that carries the immutable Lattice extension parsed from a resource. */
public interface ModelComponentsHolder extends ModelData {
    /** Pass as instance data for a display-only model with no world lights or particle emitters. */
    /** Instance data for a display-only model with no world lights or particle emitters. */
    ModelInstanceData PREVIEW = new ModelInstanceData() {};

    /**
     * Returns the immutable authored model components.
     *
     * @return model components, or {@code null} when none were authored
     */
    ModelComponents components();

    /** Installs the authored world effects for world instances, leaving {@link #PREVIEW} geometry intact. */
    @Override
    default void configureInstance(ModelInstance instance) {
        if (instance.getData() == PREVIEW) return;
        ModelComponents definition = components();
        if (definition == null) return;
        if (!definition.emitters().isEmpty()) ModelParticleRuntime.install(instance, definition);
        if (!definition.lights().isEmpty()) ModelLightRuntime.install(instance, definition);
    }
}

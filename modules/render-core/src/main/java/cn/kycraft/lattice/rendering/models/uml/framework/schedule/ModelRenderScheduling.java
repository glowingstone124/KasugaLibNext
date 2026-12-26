package cn.kycraft.lattice.rendering.models.uml.framework.schedule;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;

/** Shared scheduling domain for the model pipeline and host-renderer adapters. */
public final class ModelRenderScheduling {
    private static final RenderScheduler<ModelInstance> SCHEDULER = new DefaultRenderScheduler<>();

    private ModelRenderScheduling() {}

    /**
     * Returns the shared scheduling domain used by the model pipeline and the Minecraft compatibility
     * facade. Changes through either entry point affect the same model-instance identities.
     * @return shared model scheduler
     */
    public static RenderScheduler<ModelInstance> scheduler() {
        return SCHEDULER;
    }
}

package cn.kycraft.lattice.rendering.models.mc.backend.schedule;

/**
 * Selects the source of model visibility for the Minecraft adapter. The compatibility facade uses
 * the same scheduler as the UML model backend; its distance and frustum checks are separate.
 */
public enum RenderScheduleMode {
    /**
     * Passes the scheduler's visibility gate regardless of host-renderer callbacks.
     */
    ALWAYS,
    /**
     * Uses the persistent switch set by {@link ModelRenderScheduler#setVisible}.
     */
    MANUAL,
    /**
     * Maps to the framework's host-renderer mode. A vanilla block/entity renderer must mark the model
     * for the current or carried host pass.
     */
    VANILLA_RENDERER
}

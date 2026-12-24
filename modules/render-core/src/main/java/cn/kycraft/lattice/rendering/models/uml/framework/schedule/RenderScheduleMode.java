package cn.kycraft.lattice.rendering.models.uml.framework.schedule;

/** Visibility authority, independent of the host's renderer API. */
public enum RenderScheduleMode {
    /**
     * Passes the scheduling visibility gate for every frame. Distance and backend culling still apply.
     */
    ALWAYS,
    /**
     * Uses the persistent per-instance switch selected by {@link RenderScheduler#setVisible}.
     */
    MANUAL,
    /**
     * Requires a host-renderer mark in the current or carried frame-mark buffer.
     */
    HOST_RENDERER
}

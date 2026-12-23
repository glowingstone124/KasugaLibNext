package cn.kycraft.lattice.rendering.output.mc;

import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;

/** Captured by terrain tasks; workers must not read the render thread's mutable active registration. */
public final class CameraRenderContext implements AutoCloseable {
    private static final ThreadLocal<CameraRenderContext> CURRENT = new ThreadLocal<>();
    private final CameraRenderContext previous = CURRENT.get();
    private final CameraRenderSettings settings;
    private CameraRenderFilter filter;

    /**
     * Returns the settings active on the current thread.
     *
     * @return active settings, or {@code null} when no context is active
     */
    public static CameraRenderSettings current() {
        CameraRenderContext context = CURRENT.get();
        return context == null ? null : context.settings;
    }

    /**
     * Returns the visibility filter active on the current thread.
     *
     * @return active filter, or {@link CameraRenderFilter#ALL} when no context is active
     */
    public static CameraRenderFilter currentFilter() {
        CameraRenderContext context = CURRENT.get();
        return context == null ? CameraRenderFilter.ALL : context.filter;
    }

    /**
     * Creates a camera render context with the all-visible filter.
     *
     * @param settings camera render settings, or {@code null} to clear settings
     */
    public CameraRenderContext(CameraRenderSettings settings) {
        this(settings, CameraRenderFilter.ALL);
    }

    /**
     * Creates and activates a camera render context.
     *
     * @param settings camera render settings, or {@code null}
     * @param filter camera visibility filter
     */
    public CameraRenderContext(CameraRenderSettings settings, CameraRenderFilter filter) {
        this.settings = settings;
        this.filter = filter;
        if (settings == null && filter == CameraRenderFilter.ALL) CURRENT.remove();
        else CURRENT.set(this);
    }

    void useFilter(CameraRenderFilter filter) { this.filter = filter; }

    @Override public void close() { if (previous == null) CURRENT.remove(); else CURRENT.set(previous); }
}

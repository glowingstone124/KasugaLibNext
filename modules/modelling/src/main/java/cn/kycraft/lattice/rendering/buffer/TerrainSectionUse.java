package cn.kycraft.lattice.rendering.buffer;

import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;

/**
 * A lazy native grid can have over 100,000 sections. Before a task or buffer is
 * requested, reset() would leave a section exactly as constructed. Only the
 * sections below can own tasks, compiled state, exposed wrappers or GL names.
 */
@ApiStatus.Internal
public final class TerrainSectionUse {
    private static final RenderSection[] EMPTY = new RenderSection[0];
    /** Renderer access to the lock shared by terrain tasks and global entity drawing. */
    public interface Renderer {
        /** Returns the renderer-owned monitor protecting its global block entities. */
        Object lattice$entityMonitor();
    }

    // Match the lock held by LevelRenderer during global block entity drawing.
    // An entity may render another view, which can itself use or release terrain.
    private final Object entityUpdates;
    private volatile ArrayList<RenderSection> active = new ArrayList<>();

    /**
     * Creates a lifetime tracker for one grid, sharing the renderer's entity lock when available.
     */
    public static TerrainSectionUse forRenderer(LevelRenderer renderer) {
        Object monitor = renderer instanceof Renderer view ? view.lattice$entityMonitor() : new Object();
        return new TerrainSectionUse(monitor);
    }

    TerrainSectionUse(Object entityUpdates) {
        this.entityUpdates = entityUpdates;
    }

    /** True after the grid has permanently stopped accepting section activity. */
    public boolean retired() {
        return active == null;
    }

    /** Called once per section under this object's monitor, before publishing the first access. */
    public boolean activate(RenderSection section) {
        if (active == null) return false;
        active.add(section);
        return true;
    }

    /** Runs a global block entity change under the renderer lock only while the grid is active. */
    public void updateEntities(Runnable change) {
        synchronized (entityUpdates) {
            if (!retired()) change.run();
        }
    }

    /** Finish pending entity changes before the renderer clears its set for the next level. */
    public RenderSection[] retire() {
        synchronized (entityUpdates) {
            synchronized (this) {
                if (active == null) return EMPTY;
                RenderSection[] used = active.toArray(EMPTY);
                active = null;
                return used;
            }
        }
    }
}

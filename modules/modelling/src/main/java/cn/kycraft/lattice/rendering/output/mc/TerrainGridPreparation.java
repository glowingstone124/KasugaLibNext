package cn.kycraft.lattice.rendering.output.mc;

import cn.kycraft.lattice.rendering.buffer.TerrainSectionUse;
import cn.kycraft.lattice.rendering.buffer.VertexBufferRetirement;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelHeightAccessor;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * Prepares an empty native terrain grid in short render-thread slices before a camera
 * changes world. No source sections, world data, GL names or compilation jobs are reused.
 * A discarded preparation has only Java objects to collect. Keep at most one per view.
 */
public final class TerrainGridPreparation {
    private static TerrainGridPreparation offered;
    private final TerrainSectionUse use;
    private final SectionRenderDispatcher dispatcher;
    private final int width;
    private final int height;
    private final int base;
    private final int left;
    private final int back;
    private RenderSection[] entries;
    private int ready;

    private TerrainGridPreparation(LevelRenderer renderer, SectionRenderDispatcher dispatcher, int width,
                                   int height, int base, BlockPos near) {
        use = TerrainSectionUse.forRenderer(renderer);
        this.dispatcher = dispatcher;
        this.width = width;
        this.height = height;
        this.base = base;
        // Match ViewArea.repositionCamera for a camera at the centre of near.
        left = near.getX()+1-8-width*8;
        back = near.getZ()+1-8-width*8;
        entries = new RenderSection[width*width*height];
    }

    /**
     * @param renderer primary renderer expected to use the new grid
     * @param distance effective chunk render distance
     * @param bottom minimum block Y
     * @param sections number of vertical sections
     * @param near estimated next camera position, used only to reduce origin updates
     * @return a plan or null for an unsupported renderer or grid size
     */
    @Nullable
    public static TerrainGridPreparation begin(LevelRenderer renderer, int distance, int bottom, int sections, BlockPos near) {
        RenderSystem.assertOnRenderThread();
        if (!(renderer instanceof CameraTerrainSections terrain) || !terrain.lattice$canRetainTerrain()) return null;
        if (distance < 2 || distance > 32 || sections <= 0 || (bottom & 15) != 0) return null;
        int side = 2*distance+1;
        // Do not speculate beyond a 32 chunk, 384 block high standard grid.
        if ((long)side*side*sections > 65*65*24) return null;
        SectionRenderDispatcher dispatcher = renderer.getSectionRenderDispatcher();
        if (dispatcher == null) return null;
        return new TerrainGridPreparation(renderer,dispatcher,side,sections,bottom,near);
    }

    /** Number of sections completed so far, including after a successful installation. */
    public int prepared() { return ready; }

    /** Advances this plan on the render thread. Never schedules work on another thread.
     * @param nanos soft CPU budget for this call, checked every 32 sections
     */
    public void advance(long nanos) {
        if (entries == null || ready == entries.length || nanos <= 0) return;
        RenderSystem.assertOnRenderThread();
        VertexBufferRetirement.spread(() -> VertexBufferRetirement.buildSections(use, () -> fill(nanos)));
    }

    private void fill(long nanos) {
        long start = System.nanoTime();
        while (ready < entries.length) {
            int end = Math.min(ready+32,entries.length);
            for (; ready < end; ready++) {
                int column = ready / width;
                int x = left+Math.floorMod((ready % width)*16-left,width*16);
                int y = base+(column % height)*16;
                int z = back+Math.floorMod((column / height)*16-back,width*16);
                entries[ready] = dispatcher.new RenderSection(ready,x,y,z);
            }
            if (System.nanoTime()-start >= nanos) break;
        }
    }

    /**
     * Makes this one-shot preparation available to the matching native ViewArea during
     * the callback. Ordinary rebuilding is unchanged when the actual layout differs.
     * @param rebuild operation which replaces the view area
     */
    public void install(Runnable rebuild) {
        RenderSystem.assertOnRenderThread();
        TerrainGridPreparation previous = offered;
        offered = this;
        try {
            VertexBufferRetirement.spread(rebuild);
        } finally {
            offered = previous;
            entries = null;
        }
    }

    /** Transfers ownership of prepared sections and their usage tracker to the target view area. */
    @ApiStatus.Internal
    public record Grid(RenderSection[] sections, TerrainSectionUse use) {}

    /** Internal hook at the ordinary grid allocation site, inside the lazy buffer scope. */
    @ApiStatus.Internal
    @Nullable
    public static Grid take(ViewArea target, SectionRenderDispatcher dispatcher) {
        TerrainGridPreparation plan = offered;
        if (plan == null || plan.entries == null || plan.ready == 0 || plan.dispatcher != dispatcher
                || target.getClass() != ViewArea.class || !VertexBufferRetirement.allocateOnUse()) return null;
        LevelHeightAccessor bounds = target.getLevelHeightAccessor();
        if (target.getViewDistance()*2+1 != plan.width || bounds.getSectionsCount() != plan.height
                || bounds.getMinBuildHeight() != plan.base) return null;
        VertexBufferRetirement.buildSections(plan.use, () -> plan.fill(Long.MAX_VALUE));
        RenderSection[] sections = plan.entries;
        plan.entries = null;
        return new Grid(sections, plan.use);
    }
}

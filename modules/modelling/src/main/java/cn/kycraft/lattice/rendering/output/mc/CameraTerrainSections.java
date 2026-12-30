package cn.kycraft.lattice.rendering.output.mc;

import java.util.function.LongPredicate;
import net.minecraft.core.BlockPos;

/** Render-thread access to the terrain cache for a camera. */
@FunctionalInterface
public interface CameraTerrainSections {
    /**
     * Invalidates a camera terrain section.
     *
     * @param section packed world section coordinate
     */
    void lattice$invalidateTerrainSection(long section);

    /**
     * Returns true once the section containing a known nonempty block has a compiled mesh.
     * This does not synchronously load chunks, rebuild meshes or assert frustum visibility.
     * A renderer that only supports invalidation cannot confirm readiness and returns false.
     *
     * @param block position inside the expected nonempty section
     * @return whether a replacement mesh is available at this world coordinate
     */
    default boolean lattice$hasTerrainMesh(BlockPos block) {
        return false;
    }

    /** Whether this renderer provides native section buffers for a transition. */
    default boolean lattice$canRetainTerrain() {
        return false;
    }

    /**
     * Holds the visible sections selected by packed section position across a grid replacement.
     * Call on the render thread just before the switch and close on completion or cancellation.
     * Contents belong to the source renderer until the switch. No chunks are loaded or copied.
     *
     * @param include predicate on packed SectionPos coordinates
     * @param limit maximum number of sections to retain
     * @return a closeable view, empty for unsupported renderers
     */
    default TerrainMeshSnapshot lattice$retainTerrain(LongPredicate include, int limit) {
        return new TerrainMeshSnapshot();
    }
}

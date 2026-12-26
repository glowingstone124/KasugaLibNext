package cn.kycraft.lattice.rendering.output.mc;

/** Invalidates a camera terrain mesh by its packed world section coordinate. */
public interface CameraTerrainSections {
    /**
     * Invalidates a camera terrain section.
     *
     * @param section packed world section coordinate
     */
    void lattice$invalidateTerrainSection(long section);
}

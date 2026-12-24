package cn.kycraft.lattice.rendering.output;

/**
 * Draws an already completed view into the output destination selected by a {@link FrameOutputTarget}.
 */
@FunctionalInterface
public interface FrameBlitter {
    /**
     * Performs the final presentation draw at the destination size. The destination is selected by the
     * calling backend.
     *
     * @param width destination width in pixels
     * @param height destination height in pixels
     */
    void draw(int width, int height);
}

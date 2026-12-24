package cn.kycraft.lattice.rendering.output;

/**
 * Owns a view’s destination storage and captures the completed source into it. Implementations resize
 * to the requested dimensions and restore the previous target and viewport on success or failure. The
 * router closes the target; consumers borrow its output resource.
 *
 * @param <T> backend resource produced by capture
 */
public interface FrameOutputTarget<T> extends AutoCloseable {
    /**
     * Draws the completed source into target-owned storage and exposes the result for this publication.
     * All of the view’s subscribers share that resource; a later capture may overwrite or replace it.
     *
     * @param blitter operation that presents the completed source
     * @param width destination width in pixels
     * @param height destination height in pixels
     * @return non-null target-owned resource containing the captured frame
     */
    T capture(FrameBlitter blitter, int width, int height);
}

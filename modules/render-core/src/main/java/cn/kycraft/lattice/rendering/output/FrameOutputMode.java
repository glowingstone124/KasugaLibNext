package cn.kycraft.lattice.rendering.output;

/**
 * Selects how a receiving registration affects ordinary screen presentation after its view is captured.
 */
public enum FrameOutputMode {
    /**
     * Receives the captured resource while preserving the normal screen presentation.
     */
    MIRROR,
    /**
     * Requests that the router suppress normal presentation while this registration still holds the
     * published frame after callbacks finish.
     */
    OFFSCREEN_ONLY
}

package cn.kycraft.lattice.rendering.output;

/**
 * Describes a completed view borrowed for synchronous render-thread consumption. All subscribers to a
 * publication see the same frame object and target-owned resource. Copy the resource to owned storage
 * when retaining pixels across a new capture, a resize or closure of the last subscription.
 *
 * @param <T> backend resource type
 * @param viewId id of the captured view
 * @param frameNumber per-view capture-attempt sequence, starting at one for router-produced frames
 * @param width captured width in pixels
 * @param height captured height in pixels
 * @param resource borrowed read-only backend resource
 */
public record OutputFrame<T>(String viewId, long frameNumber, int width, int height, T resource) {}

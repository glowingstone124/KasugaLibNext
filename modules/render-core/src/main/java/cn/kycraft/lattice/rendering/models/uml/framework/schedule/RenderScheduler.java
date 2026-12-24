package cn.kycraft.lattice.rendering.models.uml.framework.schedule;

/**
 * Controls per-instance visibility, frame marks and camera-distance limits. Instances are keys by
 * object identity. Implementations serialize shared tick/render state; frustum tests, animation
 * sampling and drawing remain the renderer's work.
 * @param <I> type of mounted instance whose state is keyed by identity
 */
public interface RenderScheduler<I> {
    /**
     * Changes which authority decides visibility while preserving the instance's distance limit.
     * @param instance mounted model identity
     * @param mode visibility authority to select
     */
    void setMode(I instance, RenderScheduleMode mode);
    /**
     * Reads the active visibility authority.
     * @param instance mounted model identity
     * @return selected mode, or {@link RenderScheduleMode#ALWAYS} for an unconfigured instance
     */
    RenderScheduleMode mode(I instance);
    /**
     * Selects manual mode and records its persistent visibility switch. The distance gate remains
     * independent of this switch.
     * @param instance mounted model identity
     * @param visible whether manual visibility permits rendering
     */
    void setVisible(I instance, boolean visible);
    /**
     * Records that the host renderer reached this instance. A mark can immediately permit a
     * host-controlled draw and survives the next frame-mark exchange.
     * @param instance identity accepted by a host renderer
     */
    void markRenderedThisFrame(I instance);
    /**
     * Carries marks collected during the host pass into the model passes and starts collecting a
     * new set. Marks drop out at the following exchange unless they are renewed.
     */
    void flipFrame();
    /**
     * Discards both collected and carried marks at a view boundary. Per-instance modes, manual
     * visibility and distances remain intact.
     */
    void clearFrameMarks();
    /**
     * Checks the mark collected in the current buffer or carried by the last exchange.
     * @param instance mounted model identity
     * @return true when either buffer contains the instance
     */
    boolean wasMarkedThisFrame(I instance);
    /**
     * Tests the selected visibility authority before applying the independent distance and
     * backend-frustum checks.
     * @param instance mounted model identity
     * @return true for always-visible mode, the manual switch in manual mode, or an available host mark in host mode
     */
    boolean shouldRender(I instance);
    /**
     * Sets the maximum camera distance for this instance in host world units. A non-positive
     * distance disables the limit.
     * @param instance mounted model identity
     * @param distance finite maximum distance, or a non-positive value to remove this gate
     */
    void setMaxRenderDistance(I instance, float distance);
    /**
     * Reads the configured upper bound in host world units.
     * @param instance mounted model identity
     * @return positive maximum distance, or zero when uncapped
     */
    float maxRenderDistance(I instance);
    /**
     * Tests camera distance independently of visibility or frame marks. The boundary itself
     * is included.
     * @param instance mounted model identity
     * @param cameraDistanceSquared camera-to-model distance squared in host world units
     * @return true when uncapped or when the squared distance is within the configured radius
     */
    boolean withinRenderDistance(I instance, float cameraDistanceSquared);
    /**
     * Removes the instance's policy, distance and both kinds of frame mark. Passing null leaves
     * the scheduler unchanged.
     * @param instance identity being unmounted, or null
     */
    void detach(I instance);
    /**
     * Discards every stored policy and frame mark, returning all instances to default visibility
     * with their distance gates disabled.
     */
    void resetAll();
}

package cn.kycraft.lattice.rendering.models.mc.backend.schedule;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.framework.schedule.ModelRenderScheduling;
import cn.kycraft.lattice.rendering.models.uml.framework.schedule.RenderScheduler;

import java.util.Objects;

/**
 * Minecraft facade over the shared UML model scheduler. Vanilla renderer callbacks mark models
 * here; both these calls and the framework API see the same policies and frame marks.
 */
public final class ModelRenderScheduler {
    private ModelRenderScheduler() {}

    /**
     * Obtains the shared scheduler used by Minecraft models and their render pipeline.
     * @return mutable scheduler shared with {@link ModelRenderScheduling#scheduler()}
     */
    public static RenderScheduler<ModelInstance> scheduler() { return ModelRenderScheduling.scheduler(); }
    /**
     * Maps the Minecraft visibility policy onto the shared framework scheduler. In particular,
     * {@link RenderScheduleMode#VANILLA_RENDERER} selects the framework host-renderer mode.
     * @param instance mounted model to configure
     * @param mode Minecraft visibility policy
     * @throws NullPointerException if the instance or mode is null
     */
    public static void setMode(ModelInstance instance, RenderScheduleMode mode) {
        scheduler().setMode(instance, switch (Objects.requireNonNull(mode, "mode")) {
            case ALWAYS -> cn.kycraft.lattice.rendering.models.uml.framework.schedule.RenderScheduleMode.ALWAYS;
            case MANUAL -> cn.kycraft.lattice.rendering.models.uml.framework.schedule.RenderScheduleMode.MANUAL;
            case VANILLA_RENDERER -> cn.kycraft.lattice.rendering.models.uml.framework.schedule.RenderScheduleMode.HOST_RENDERER;
        });
    }
    /**
     * Translates the shared scheduler's policy back to its Minecraft name.
     * @param instance mounted model identity
     * @return current Minecraft policy, or {@link RenderScheduleMode#ALWAYS} for an unconfigured model
     */
    public static RenderScheduleMode mode(ModelInstance instance) {
        return switch (scheduler().mode(instance)) {
            case ALWAYS -> RenderScheduleMode.ALWAYS;
            case MANUAL -> RenderScheduleMode.MANUAL;
            case HOST_RENDERER -> RenderScheduleMode.VANILLA_RENDERER;
        };
    }
    /**
     * Selects manual mode and records its persistent visibility switch. The distance gate remains
     * independent of this switch.
     * @param instance mounted model identity
     * @param visible whether manual visibility permits rendering
     * @throws NullPointerException if the instance is null
     */
    public static void setVisible(ModelInstance instance, boolean visible) { scheduler().setVisible(instance, visible); }
    /**
     * Records that the vanilla renderer reached this instance. A mark can immediately permit a
     * vanilla-controlled draw and survives the next frame-mark exchange.
     * @param instance identity accepted by a vanilla renderer
     * @throws NullPointerException if the instance is null
     */
    public static void markRenderedThisFrame(ModelInstance instance) { scheduler().markRenderedThisFrame(instance); }
    /**
     * Sets a per-model distance gate independently of its visibility policy.
     * @param instance mounted model identity
     * @param blocks finite radius in blocks; a non-positive radius disables the gate
     * @throws IllegalArgumentException if the radius is not finite
     * @throws NullPointerException if the instance is null
     */
    public static void setMaxRenderDistance(ModelInstance instance, float blocks) { scheduler().setMaxRenderDistance(instance, blocks); }
    /**
     * Reads the configured upper bound in blocks.
     * @param instance mounted model identity
     * @return positive maximum distance, or zero when uncapped
     */
    public static float maxRenderDistance(ModelInstance instance) { return scheduler().maxRenderDistance(instance); }
    /**
     * Carries marks collected during the host pass into the model passes and starts collecting a
     * new set. Marks drop out at the following exchange unless they are renewed.
     */
    public static void flipFrame() { scheduler().flipFrame(); }
    /**
     * Checks the mark collected in the current buffer or carried by the last exchange.
     * @param instance mounted model identity
     * @return true when either buffer contains the instance
     */
    public static boolean wasMarkedThisFrame(ModelInstance instance) { return scheduler().wasMarkedThisFrame(instance); }
    /**
     * Tests the selected visibility authority before applying the independent distance and
     * backend-frustum checks.
     * @param instance mounted model identity
     * @return true for always-visible mode, the manual switch in manual mode, or an available host mark in vanilla-renderer mode
     */
    public static boolean shouldRender(ModelInstance instance) { return scheduler().shouldRender(instance); }
    /**
     * Tests camera distance independently of visibility or frame marks. The boundary itself
     * is included.
     * @param instance mounted model identity
     * @param distanceSquared camera-to-model distance squared in blocks
     * @return true when uncapped or when the squared distance is within the configured radius
     */
    public static boolean withinRenderDistance(ModelInstance instance, float distanceSquared) {
        return scheduler().withinRenderDistance(instance, distanceSquared);
    }
    /**
     * Removes the instance's policy, distance and both kinds of frame mark. Passing null leaves
     * the scheduler unchanged.
     * @param instance identity being unmounted, or null
     */
    public static void detach(ModelInstance instance) { scheduler().detach(instance); }
    /**
     * Discards every stored policy and frame mark, returning all instances to default visibility
     * with their distance gates disabled.
     */
    public static void resetAll() { scheduler().resetAll(); }
}

package cn.kycraft.lattice.rendering.models.uml.framework.schedule;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Identity-keyed visibility policies and host render marks. All shared map and mark-buffer
 * access is serialized on one scheduler lock. A new instance is visible, has no distance cap,
 * and starts with the manual visibility switch enabled.
 * @param <I> mounted instance type, compared by reference
 */
public final class DefaultRenderScheduler<I> implements RenderScheduler<I> {
    private final Object lock = new Object();
    private final Map<I, Policy> policies = new IdentityHashMap<>();
    private Set<I> markedThisFrame = Collections.newSetFromMap(new IdentityHashMap<>());
    private Set<I> consumedMarks = Collections.newSetFromMap(new IdentityHashMap<>());

    /**
     * Changes which authority decides visibility while preserving its stored manual switch and distance limit.
     * @param instance mounted model identity
     * @param mode visibility authority to select
     * @throws NullPointerException if the instance or mode is null
     */
    public void setMode(I instance, RenderScheduleMode mode) {
        Objects.requireNonNull(instance, "instance");
        Objects.requireNonNull(mode, "mode");
        synchronized (lock) {
            policies.computeIfAbsent(instance, ignored -> new Policy()).mode = mode;
        }
    }

    /**
     * Reads the active visibility authority.
     * @param instance mounted model identity
     * @return selected mode, or {@link RenderScheduleMode#ALWAYS} for an unconfigured instance
     */
    public RenderScheduleMode mode(I instance) {
        synchronized (lock) {
            Policy policy = policies.get(instance);
            return policy == null ? RenderScheduleMode.ALWAYS : policy.mode;
        }
    }

    /**
     * Selects manual mode and records its persistent visibility switch. The distance gate remains
     * independent of this switch.
     * @param instance mounted model identity
     * @param visible whether manual visibility permits rendering
     * @throws NullPointerException if the instance is null
     */
    public void setVisible(I instance, boolean visible) {
        Objects.requireNonNull(instance, "instance");
        synchronized (lock) {
            Policy policy = policies.computeIfAbsent(instance, ignored -> new Policy());
            policy.mode = RenderScheduleMode.MANUAL;
            policy.manualVisible = visible;
        }
    }

    /**
     * Records that the host renderer reached this instance. A mark can immediately permit a
     * host-controlled draw and survives the next frame-mark exchange.
     * @param instance identity accepted by a host renderer
     * @throws NullPointerException if the instance is null
     */
    public void markRenderedThisFrame(I instance) {
        Objects.requireNonNull(instance, "instance");
        synchronized (lock) {
            markedThisFrame.add(instance);
        }
    }

    /**
     * Sets the maximum camera distance for this instance in host world units. A non-positive
     * distance disables the limit.
     * @param instance mounted model identity
     * @param blocks finite radius in world units; zero or a negative value removes an existing cap
     * @throws IllegalArgumentException if the distance is not finite
     * @throws NullPointerException if the instance is null
     */
    public void setMaxRenderDistance(I instance, float blocks) {
        Objects.requireNonNull(instance, "instance");
        if (!Float.isFinite(blocks)) throw new IllegalArgumentException("Distance must be finite");
        synchronized (lock) {
            if (!(blocks > 0f)) {
                Policy policy = policies.get(instance);
                if (policy != null) policy.maxRenderDistance = 0f;
                return;
            }
            policies.computeIfAbsent(instance, ignored -> new Policy()).maxRenderDistance = blocks;
        }
    }

    /**
     * Reads the configured upper bound in host world units.
     * @param instance mounted model identity
     * @return positive maximum distance, or zero when uncapped
     */
    public float maxRenderDistance(I instance) {
        synchronized (lock) {
            Policy policy = policies.get(instance);
            return policy == null ? 0f : policy.maxRenderDistance;
        }
    }

    /**
     * Carries marks collected during the host pass into the model passes and starts collecting a
     * new set. Marks drop out at the following exchange unless they are renewed.
     */
    public void flipFrame() {
        synchronized (lock) {
            Set<I> swap = consumedMarks;
            consumedMarks = markedThisFrame;
            markedThisFrame = swap;
            markedThisFrame.clear();
        }
    }

    /**
     * Discards both collected and carried marks at a view boundary. Per-instance modes, manual
     * visibility and distances remain intact.
     */
    public void clearFrameMarks() {
        synchronized (lock) {
            markedThisFrame.clear();
            consumedMarks.clear();
        }
    }

    /**
     * Checks the mark collected in the current buffer or carried by the last exchange.
     * @param instance mounted model identity
     * @return true when either buffer contains the instance
     */
    public boolean wasMarkedThisFrame(I instance) {
        synchronized (lock) {
            return consumedMarks.contains(instance) || markedThisFrame.contains(instance);
        }
    }

    /**
     * Tests the selected visibility authority before applying the independent distance and
     * backend-frustum checks.
     * @param instance mounted model identity
     * @return true for always-visible mode, the manual switch in manual mode, or an available host mark in host mode
     */
    public boolean shouldRender(I instance) {
        synchronized (lock) {
            Policy policy = policies.get(instance);
            if (policy == null) return true; // ALWAYS
            return switch (policy.mode) {
                case ALWAYS -> true;
                case MANUAL -> policy.manualVisible;
                case HOST_RENDERER -> consumedMarks.contains(instance)
                        || markedThisFrame.contains(instance);
            };
        }
    }

    /**
     * Tests camera distance independently of visibility or frame marks. The boundary itself
     * is included.
     * @param instance mounted model identity
     * @param cameraDistanceSquared camera-to-model distance squared in host world units
     * @return true when uncapped or when the squared distance is within the configured radius
     */
    public boolean withinRenderDistance(I instance, float cameraDistanceSquared) {
        float maximum;
        synchronized (lock) {
            Policy policy = policies.get(instance);
            maximum = policy == null ? 0f : policy.maxRenderDistance;
        }
        return !(maximum > 0f) || cameraDistanceSquared <= maximum * maximum;
    }

    /**
     * Removes the instance's policy, distance and both kinds of frame mark. Passing null leaves
     * the scheduler unchanged.
     * @param instance identity being unmounted, or null
     */
    public void detach(I instance) {
        if (instance == null) return;
        synchronized (lock) {
            policies.remove(instance);
            markedThisFrame.remove(instance);
            consumedMarks.remove(instance);
        }
    }

    /**
     * Discards every stored policy and frame mark, returning all instances to default visibility
     * with their distance gates disabled.
     */
    public void resetAll() {
        synchronized (lock) {
            policies.clear();
            markedThisFrame.clear();
            consumedMarks.clear();
        }
    }

    private static final class Policy {
        private RenderScheduleMode mode = RenderScheduleMode.ALWAYS;
        private boolean manualVisible = true;
        private float maxRenderDistance;
    }
}

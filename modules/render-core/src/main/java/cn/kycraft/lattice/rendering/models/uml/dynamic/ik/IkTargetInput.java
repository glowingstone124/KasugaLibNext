package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * Runtime goal in solver coordinates. To evaluate a task, the mask and
 * weights together must select at least one positively weighted channel.
 *
 * @param pose target position in blocks and orientation as a unit quaternion
 * @param mask the resolved task channels
 * @param weights resolved finite, nonnegative channel weights
 */
public record IkTargetInput(
        IkPose pose,
        IkTaskMask mask,
        IkTaskWeights weights) {

    /**
     * Stores the resolved target components. The runtime checks channel
     * activation and provider support when accepting a task.
     *
     * @throws IllegalArgumentException if any component is null
     */
    public IkTargetInput {
        if (pose == null) {
            throw new IllegalArgumentException("target input pose must not be null");
        }
        if (mask == null) {
            throw new IllegalArgumentException("target input mask must not be null");
        }
        if (weights == null) {
            throw new IllegalArgumentException("target input weights must not be null");
        }
    }

    /**
     * Pairs a caller-supplied solver pose with a target definition's mask and weights.
     *
     * @param pose solver-space pose for the current goal
     * @param target definition supplying the resolved mask and weights
     * @return the runtime input with the given pose and definition channels
     * @throws IllegalArgumentException if the pose or definition is null
     */
    public static IkTargetInput fromTarget(IkPose pose, TargetDefinition target) {
        if (target == null) {
            throw new IllegalArgumentException("target definition must not be null");
        }
        return new IkTargetInput(pose, target.mask(), target.weights());
    }
}

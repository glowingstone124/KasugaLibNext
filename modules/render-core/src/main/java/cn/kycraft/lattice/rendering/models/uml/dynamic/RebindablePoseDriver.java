package cn.kycraft.lattice.rendering.models.uml.dynamic;

/**
 * A pose driver that can move its output to a replacement instance while retaining logical playback.
 *
 * <p>Install the driver through {@link ModelPoseBinding#install(ModelInstance, PoseDriver)} when
 * the host owns the pose slot. The binding coordinates the slot handoff during model replacement.
 */
public interface RebindablePoseDriver extends PoseDriver {
    /**
     * Retargets future pose samples to the replacement without restarting compatible playback.
     *
     * <p>When invoked on a binding's source, move the pose destination before returning. The
     * {@link ModelPoseBinding} moves its own model association and slot after this call succeeds.
     *
     * @param fresh non-null replacement instance that receives future pose writes
     */
    void rebind(ModelInstance fresh);
}

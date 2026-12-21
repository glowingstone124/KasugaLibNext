package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 求解空间中的一个 pose。位置单位 block、朝向为无量纲单位 quaternion。
 * 构造后不可变、不含 Bone，可跨模型共享；JOML 可变值在构造和访问时都复制。
 */
public record IkPose(
        /** 单位：block。位置分量必须有限。 */
        Vector3f position,
        /** 单位：无量纲 quaternion。分量有限且长度为 1；q 与 -q 表示同一姿态。 */
        Quaternionf orientation) {

    /**
     * Creates an immutable pose from a position and orientation in solver space.
     *
     * @param position finite position in blocks
     * @param orientation finite unit quaternion
     * @throws IllegalArgumentException if either input is null, a component is not finite,
     *         or the quaternion's squared length differs from one by more than {@code 1e-4}
     */
    public IkPose {
        if (position == null) {
            throw new IllegalArgumentException("pose.position must not be null");
        }
        if (orientation == null) {
            throw new IllegalArgumentException("pose.orientation must not be null");
        }
        /** 单位：block。位置分量必须有限。 */
        if (!Float.isFinite(position.x) || !Float.isFinite(position.y) || !Float.isFinite(position.z)) {
            throw new IllegalArgumentException("pose position must be finite");
        }
        /** 单位：无量纲 quaternion。分量有限且长度为 1。 */
        IkValidation.requireUnitQuaternion(orientation, "pose orientation");
        position = new Vector3f(position);
        orientation = new Quaternionf(orientation);
    }

    /** @return an independent copy of the solver-space position in blocks */
    @Override
    public Vector3f position() {
        return new Vector3f(position);
    }

    /** @return an independent copy of the solver-space orientation as a unit quaternion */
    @Override
    public Quaternionf orientation() {
        return new Quaternionf(orientation);
    }

    /**
     * 单位：block/radian。identity pose；仅供同包定义与解析器补齐默认值。
     */
    static IkPose identity() {
        return new IkPose(new Vector3f(), new Quaternionf());
    }
}

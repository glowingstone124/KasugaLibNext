package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 指定 IK 链如何使用宿主提供的局部姿态。此策略只描述求值方式，不保存姿态状态。
 */
public enum PosePolicy {
    /**
     * 在宿主提供的局部姿态上组合 IK 校正，写回限于链拥有的自由度。
     * 这是链定义的默认策略。
     */
    COMPOSE,

    /**
     * 应用于兼容模式的旧版链。链启用时，其关节链节的动画局部变换
     * 在求值前以恒等变换为起点，再应用绑定姿态、形变与 IK 校正。
     */
    LEGACY_REPLACE_LOCAL
}

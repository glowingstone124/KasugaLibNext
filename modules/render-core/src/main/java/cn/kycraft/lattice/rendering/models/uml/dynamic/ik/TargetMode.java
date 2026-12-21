package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 目标模式，替代原稿的 mode 字符串。position/pose/legacy_direction 决定默认 mask/weights，
 * 不改变运行时的求解空间或坐标约定。
 */
public enum TargetMode {
    /** Position target; defaults to the three translation channels with unit position weight. */
    POSITION,
    /** Pose target; defaults to all six channels with unit position and orientation weights. */
    POSE,
    /**
     * Direction target for legacy-compatible chains. Its default mask and weights match
     * {@link #POSITION}.
     */
    LEGACY_DIRECTION
}

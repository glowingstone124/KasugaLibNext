package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 指定 IK 链如何处理未达到容差的求解结果。链定义的默认策略为 {@link #KEEP_LAST_VALID}。
 */
public enum FailurePolicy {
    /**
     * 候选通过校验并达到容差时应用候选；进入回退路径时优先使用仍合法的上次已提交校正，
     * 其次使用投影到关节约束内的基准姿态。
     */
    KEEP_LAST_VALID,

    /**
     * 用于旧版链的兼容模式。候选通过兼容模式的校验时，即使位置残差仍高于容差，
     * 也可提交求解器返回的有限部分解。
     */
    LEGACY_BEST_FINITE,

    /**
     * 为未来的最优有效候选策略保留。当前运行时支持 {@link #KEEP_LAST_VALID}
     * 与旧版兼容策略 {@link #LEGACY_BEST_FINITE}。
     */
    ACCEPT_BEST_VALID
}

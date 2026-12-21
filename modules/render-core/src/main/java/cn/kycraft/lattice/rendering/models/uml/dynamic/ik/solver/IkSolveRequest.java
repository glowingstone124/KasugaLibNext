package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.Objects;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTargetInput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.SolverSettings;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;

/**
 * 一次链求解的不可变输入视图：已绑定链、求解空间目标、算法设置与显式预算。
 * 目标已按 frame-chain → frame-target → persistent-chain → persistent-target → 定义 source
 * 的优先级解析，mask/weights 是本次请求的规范化值。
 */
public record IkSolveRequest(
        /** 单位：无。本次求解的已绑定链，含 root/link/effector 与有效 ID。 */
        BoundIkChain chain,
        /** 单位：block/radian。求解空间目标与任务 mask/weights。 */
        IkTargetInput target,
        /** 单位：block/radian。该链的不可变 solver 设置。 */
        SolverSettings settings,
        /** 单位：work unit。本次调用允许预留的总预算，非负。 */
        int workBudget) {

    /**
     * 创建一次求解调用的输入。此次调用的预算独立于算法设置中的总步数预算。
     *
     * @param chain 本次求解的已绑定链
     * @param target 已解析到求解空间的目标，包括任务通道及权重
     * @param settings 此次求解使用的算法配置
     * @param workBudget 本次调用可预留的非负工作单位上限
     * @throws NullPointerException 若链、目标或设置为 {@code null}
     * @throws IllegalArgumentException 若本次预算为负数
     */
    public IkSolveRequest {
        Objects.requireNonNull(chain, "chain");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(settings, "settings");
        if (workBudget < 0) {
            throw new IllegalArgumentException("workBudget must be non-negative");
        }
    }

    /**
     * 返回绑定后的链标识符，供诊断使用。
     *
     * @return 链的有效 ID
     */
    public String chainId() {
        return chain.id();
    }
}

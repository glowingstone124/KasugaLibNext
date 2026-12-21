package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

/**
 * 单条链的求解器实例。solve 只读取 {@link IkPoseAccess} 的候选 scratch，并把候选 correction 写入
 * {@link IkPoseWriter}；它不直接提交宿主姿态，也不拥有最终 IkSolveResult。
 */
public interface IkSolver extends AutoCloseable {

    /**
     * 在请求的预算内求解一次，将候选校正写入临时姿态，由运行时校验并决定是否提交。
     *
     * @param request 已绑定链、求解空间目标、算法设置及本次调用的工作预算
     * @param pose 本次尝试可读的临时姿态
     * @param candidate 本次尝试可写的临时姿态
     * @return 后端状态、实际外层迭代次数、累计预留工作量和诊断
     */
    IkSolveAttempt solve(IkSolveRequest request, IkPoseAccess pose, IkPoseWriter candidate);

    /** 关闭本实例独占的资源；必须幂等，且不得影响其它 runtime/链。 */
    @Override
    void close();
}

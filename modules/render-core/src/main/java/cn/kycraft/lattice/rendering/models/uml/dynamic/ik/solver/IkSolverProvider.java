package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.Set;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;

/**
 * 一个可注册的求解器 provider。registry 在注册时快照 {@link #capabilities()}，因此 provider
 * 之后修改返回集合不会影响已完成的绑定。provider 不得持有跨实例的 scratch 或最近一次解。
 */
public interface IkSolverProvider {

    /**
     * 稳定算法 ID，例如 {@code lattice:caliko}；同一 registry 内不得重复。
     *
     * @return 非空白的算法 ID
     */
    String id();

    /**
     * 返回本 provider 支持的能力；允许返回可变集合，registry 会防御复制。
     *
     * @return 非 null 的能力集合，其中每项均非 null
     */
    Set<IkCapability> capabilities();

    /**
     * 单位：无。为一条已绑定链创建独占求解器实例。失败可抛异常；runtime 负责关闭更早创建的实例。
     *
     * @param chain 要求解的已绑定链
     * @return 此链独占的求解器实例
     */
    IkSolver create(BoundIkChain chain);
}

package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.EnumSet;
import java.util.Set;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ResolvedJointDof.DofKind;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;

/**
 * {@code lattice:dls} 使用阻尼最小二乘算法在同一轮迭代中求解单链的位置和朝向。
 *
 * <p>使用 {@link JointReference#BIND} 参考和 REVOLUTE、SPHERICAL、PRISMATIC 或 MIXED
 * 链节。可指定关节帧、末端偏移和部分位置轴。为每个活动旋转或有界平移变量提供一个
 * {@code variableScales} 条目，并将链作为独立求解单元绑定。</p>
 *
 * <p>{@link #SEED_CURRENT} 从当前输入姿态提取变量，{@link #SEED_BIND} 从绑定零位开始，
 * 两者都将初值投影到硬限位。{@link #SEED_PREVIOUS} 沿用当前输入策略，因而使用运行时已采纳
 * 的修正作为输入的一部分。</p>
 *
 * @see #validate(ChainDefinition)
 * @see IkSolverRegistry#defaults()
 */
public final class DlsSolverProvider implements IkSolverProvider {

    /** 单位：无。稳定算法 ID。 */
    public static final String ID = "lattice:dls";

    /** 单位：无。当前候选姿态 seed，推荐默认。 */
    public static final String SEED_CURRENT = "current";
    /** 单位：无。绑定零位 seed。 */
    public static final String SEED_BIND = "bind";
    /** 单位：无。与 {@code current} 同义的兼容名称，始终从当前输入姿态取 seed。 */
    public static final String SEED_PREVIOUS = "previous";

    /** 单位：无。公开支持的 seed 字符串；bind/build-time 对其它值明确拒绝。 */
    public static final Set<String> SEED_STRATEGIES = Set.of(
            SEED_CURRENT, SEED_BIND, SEED_PREVIOUS);

    /** 单位：个。单链活动旋转与平移变量总数上限，用于给线性系统一个明确上界。 */
    public static final int MAX_DOF = 32;
    /**
     * 早期单轴实现使用的变量数上限名称。
     *
     * @deprecated 使用 {@link #MAX_DOF} 表示所有活动旋转和平移变量的上限。
     */
    @Deprecated
    public static final int MAX_HINGES = MAX_DOF;
    /** 一条链的链节数上限。 */
    public static final int MAX_JOINTS = 32;

    static final Set<IkCapability> CAPABILITIES = Set.copyOf(EnumSet.of(
            IkCapability.POSITION,
            IkCapability.COUPLED_POSE,
            IkCapability.HINGE,
            IkCapability.SPHERICAL,
            IkCapability.FREE_ROTATION,
            IkCapability.PER_AXIS_DOF,
            IkCapability.TRANSLATION,
            IkCapability.PRISMATIC,
            IkCapability.BIND_REFERENCE,
            IkCapability.JOINT_FRAME,
            IkCapability.PARTIAL_POSITION_MASK,
            IkCapability.EFFECTOR_OFFSET));

    /**
     * 按原样匹配策略名称。
     *
     * @param strategy 要查找的策略名称，可为 {@code null}
     * @return 该名称是否属于 {@link #SEED_STRATEGIES}
     */
    public static boolean supportsSeed(String strategy) {
        return strategy != null && SEED_STRATEGIES.contains(strategy);
    }

    /**
     * 检查单链的关节类型、参考姿态、平移轴的有界性、变量预算和求解设置。
     * 绑定时由此检查 provider 的链设置，并由 binder 另外检查目标、角色映射和组关系。
     *
     * @param chain 待检查的定义，可传 {@code null} 获取缺少定义的诊断
     * @return 首个设置问题的诊断文本，或 {@code null} 表示设置通过
     */
    public static String validate(ChainDefinition chain) {
        if (chain == null) {
            return "chain definition must not be null";
        }
        if (chain.terminalJoint() != null) {
            return "lattice:dls does not support a terminal joint";
        }
        int dofs = 0;
        for (JointDefinition link : chain.links()) {
            var resolved = link.resolveDof();
            if (resolved.translationAxes().stream().anyMatch(axis -> axis.state()
                    == cn.kycraft.lattice.rendering.models.uml.dynamic.ik.DofState.FREE)) {
                return "lattice:dls FREE translation is unsupported until finite reachability bounds are defined, role '"
                        + link.role() + "'";
            }
            if (resolved.kind() != DofKind.REVOLUTE && resolved.kind() != DofKind.SPHERICAL
                    && resolved.kind() != DofKind.PRISMATIC && resolved.kind() != DofKind.MIXED) {
                return "lattice:dls only drives REVOLUTE/SPHERICAL/PRISMATIC/MIXED links, found " + resolved.kind()
                        + " on role '" + link.role() + "'";
            }
            if (link.reference() != JointReference.BIND) {
                return "lattice:dls requires BIND reference joints, role '" + link.role()
                        + "' uses " + link.reference();
            }
            dofs += resolved.activeCount();
        }
        if (dofs > MAX_DOF) {
            return "lattice:dls supports at most " + MAX_DOF + " compiled DOF, chain has " + dofs;
        }
        if (chain.links().size() > MAX_JOINTS) {
            return "lattice:dls supports at most " + MAX_JOINTS + " joints, chain has " + chain.links().size();
        }
        if (!supportsSeed(chain.solver().seedStrategy())) {
            return "lattice:dls does not support seed strategy '" + chain.solver().seedStrategy()
                    + "'; use one of " + SEED_STRATEGIES;
        }
        int scales = chain.solver().variableScales().length;
        if (scales != dofs) {
            return "lattice:dls variableScales count " + scales + " must equal the "
                    + dofs + " compiled DOF count";
        }
        return null;
    }

    /**
     * @return 耦合位姿求解器的算法 ID {@link #ID}
     */
    @Override
    public String id() {
        return ID;
    }

    /**
     * @return 位姿任务、关节类型、参考帧和偏移等功能的不可变能力集合
     */
    @Override
    public Set<IkCapability> capabilities() {
        return CAPABILITIES;
    }

    /**
     * 复核链设置并为此链创建一个 DLS 求解器。后续请求须引用同一个链实例。
     *
     * @param chain 已按 DLS 能力完成绑定的链
     * @return 此链独占的求解器
     * @throws IllegalArgumentException 当 {@link #validate(ChainDefinition)} 发现设置问题时
     * @throws NullPointerException 若链为 {@code null}
     */
    @Override
    public IkSolver create(BoundIkChain chain) {
        String violation = validate(chain.definition());
        if (violation != null) {
            throw new IllegalArgumentException(violation);
        }
        return new DlsSolver(chain);
    }
}

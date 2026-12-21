package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.EnumSet;
import java.util.Set;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkChain;

/**
 * {@code lattice:caliko} 使用 Caliko 1.3.8 的 FABRIK 算法求解单链位置，
 * 并将求出的段方向转换为局部旋转修正。
 *
 * <p>为完整 XYZ 位置任务选用此算法。使用输入姿态参考、默认关节帧和默认末端偏移，
 * 并以末端骨骼作为求解端点。支持自由旋转和旧版 Euler 链节；旧版兼容链也可使用
 * 旧版 hinge/rotor 链节和方向目标。</p>
 *
 * @see IkSolverRegistry#defaults()
 */
public final class CalikoPositionSolverProvider implements IkSolverProvider {

    /** 单位：无。默认 provider 的稳定算法 ID。 */
    public static final String ID = "lattice:caliko";

    static final Set<IkCapability> CAPABILITIES = Set.copyOf(EnumSet.of(
            IkCapability.POSITION,
            IkCapability.FREE_ROTATION,
            IkCapability.LEGACY_EULER, IkCapability.LEGACY_HINGE, IkCapability.LEGACY_ROTOR,
            IkCapability.LEGACY_DIRECTION));

    /**
     * @return 默认位置求解器的算法 ID {@link #ID}
     */
    @Override
    public String id() {
        return ID;
    }

    /**
     * @return 完整位置求解、自由旋转及旧版关节与方向目标的不可变能力集合
     */
    @Override
    public Set<IkCapability> capabilities() {
        return CAPABILITIES;
    }

    /**
     * 为使用 {@link #ID} 绑定的链创建 FABRIK 位置求解器。
     * 求解请求须引用同一个链实例。
     *
     * @param chain 已按 Caliko 能力完成绑定的链
     * @return 此链独占的求解器
     */
    @Override
    public IkSolver create(BoundIkChain chain) {
        return new CalikoPositionSolver(chain);
    }
}

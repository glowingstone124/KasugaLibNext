package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import java.util.EnumSet;
import java.util.Set;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkPose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskMask;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkTaskWeights;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointReference;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.JointType;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.TargetMode;

/**
 * 从 IK 链与任务推导所需的 {@link IkCapability}。绑定时用目标定义，运行时用当前任务输入。
 * 可将推导结果与 {@link IkSolverRegistry#capabilitiesOf(String)} 的注册快照比较，
 * 确认求解器是否覆盖所需能力。
 */
public final class IkCapabilityRequirements {

    private IkCapabilityRequirements() {
    }

    /**
     * 推导绑定阶段所需的链和任务能力。任务能力来自目标定义中的 mask 和权重，
     * {@link TargetMode#LEGACY_DIRECTION} 还会加入 {@link IkCapability#LEGACY_DIRECTION}。
     *
     * @param chain 待绑定的链定义
     * @param target 该链引用的目标定义
     * @return 链和目标所需能力的独立、可修改集合
     */
    public static Set<IkCapability> forChainTarget(ChainDefinition chain, TargetDefinition target) {
        EnumSet<IkCapability> required = EnumSet.noneOf(IkCapability.class);
        required.addAll(forChain(chain));
        required.addAll(forTask(target.mode(), target.mask(), target.weights()));
        return required;
    }

    /**
     * 把当前任务输入的能力需求与链的结构需求合并。
     * 用于设置运行时目标或求解前核对当前任务。
     *
     * @param chain 当前已绑定链的定义
     * @param mask 当前任务启用的位置轴和朝向误差轴
     * @param weights 当前任务的位置权重和朝向权重
     * @return 链和当前任务所需能力的独立、可修改集合
     * @see #forInput(IkTaskMask, IkTaskWeights)
     */
    public static Set<IkCapability> forChainInput(ChainDefinition chain, IkTaskMask mask, IkTaskWeights weights) {
        EnumSet<IkCapability> required = EnumSet.noneOf(IkCapability.class);
        required.addAll(forChain(chain));
        required.addAll(forInput(mask, weights));
        return required;
    }

    /**
     * 仅按当前任务的轴开关和权重推导能力。通道至少启用一轴且对应权重大于零时参与推导：
     * 位置通道需要 {@link IkCapability#POSITION}，其中仅启用一或两轴时还需要
     * {@link IkCapability#PARTIAL_POSITION_MASK}；朝向通道需要 {@link IkCapability#COUPLED_POSE}。
     *
     * @param mask 任务启用的位置轴和朝向误差轴
     * @param weights 任务的位置权重和朝向权重
     * @return 当前任务所需能力的独立、可修改集合；两通道都未激活时为空
     */
    public static Set<IkCapability> forInput(IkTaskMask mask, IkTaskWeights weights) {
        return forTask(null, mask, weights);
    }

    /**
     * 汇总链节与末端关节的结构能力。对显式逐轴自由度使用实际活动轴推导关节能力，
     * 对预设关节使用该类型的能力。独立末端关节、活动平移轴、BIND 参考、非恒等关节帧
     * 以及非恒等末端偏移各会加入相应能力。
     *
     * @param chain 待检查的链定义
     * @return 链结构所需能力的独立、可修改集合
     */
    public static Set<IkCapability> forChain(ChainDefinition chain) {
        EnumSet<IkCapability> required = EnumSet.noneOf(IkCapability.class);
        for (JointDefinition link : chain.links()) {
            addJoint(required, link);
        }
        if (chain.terminalJoint() != null) {
            required.add(IkCapability.TERMINAL_JOINT);
            addJoint(required, chain.terminalJoint());
        }
        if (!isIdentity(chain.effectorOffset())) {
            required.add(IkCapability.EFFECTOR_OFFSET);
        }
        return required;
    }

    private static EnumSet<IkCapability> forTask(TargetMode mode, IkTaskMask mask, IkTaskWeights weights) {
        EnumSet<IkCapability> required = EnumSet.noneOf(IkCapability.class);
        if (mode == TargetMode.LEGACY_DIRECTION) {
            required.add(IkCapability.LEGACY_DIRECTION);
        }
        boolean positionActive = weights.position() > 0f && (mask.px() || mask.py() || mask.pz());
        boolean orientationActive = weights.orientation() > 0f && (mask.rx() || mask.ry() || mask.rz());
        if (positionActive) {
            required.add(IkCapability.POSITION);
            if (!mask.px() || !mask.py() || !mask.pz()) {
                required.add(IkCapability.PARTIAL_POSITION_MASK);
            }
        }
        if (orientationActive) {
            required.add(IkCapability.COUPLED_POSE);
        }
        return required;
    }

    private static void addJoint(EnumSet<IkCapability> required, JointDefinition joint) {
        if (joint.dof() != null) {
            required.add(IkCapability.PER_AXIS_DOF);
            var dof = joint.resolveDof();
            if (dof.rotationCount() > 0) {
                required.add(dof.rotationCount() == 1 ? IkCapability.HINGE : IkCapability.SPHERICAL);
            }
            if (dof.translationCount() > 0) { required.add(IkCapability.TRANSLATION); }
            if (dof.activeCount() == 0) { required.add(IkCapability.FIXED_JOINT); }
        } else {
            required.add(switch (joint.type()) {
                case FREE_ROTATION -> IkCapability.FREE_ROTATION;
                case FIXED -> IkCapability.FIXED_JOINT;
                case LEGACY_EULER -> IkCapability.LEGACY_EULER;
                case LEGACY_HINGE -> IkCapability.LEGACY_HINGE;
                case LEGACY_ROTOR -> IkCapability.LEGACY_ROTOR;
                case HINGE -> IkCapability.HINGE;
                case ROTOR -> IkCapability.ROTOR;
                case SWING_TWIST -> IkCapability.SWING_TWIST;
                case PRISMATIC -> IkCapability.PRISMATIC;
            });
        }
        if (joint.resolveDof().translationCount() > 0) { required.add(IkCapability.TRANSLATION); }
        if (joint.reference() != JointReference.INPUT) {
            required.add(IkCapability.BIND_REFERENCE);
        }
        if (!isIdentity(joint.frameOrientation())) {
            required.add(IkCapability.JOINT_FRAME);
        }
    }

    private static boolean isIdentity(IkPose pose) {
        Vector3f position = pose.position();
        Quaternionf orientation = pose.orientation();
        return position.x == 0f && position.y == 0f && position.z == 0f
                && isIdentity(orientation);
    }

    private static boolean isIdentity(Quaternionf quaternion) {
        return quaternion.x == 0f && quaternion.y == 0f && quaternion.z == 0f
                && Math.abs(quaternion.w) == 1f;
    }
}

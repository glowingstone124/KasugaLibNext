package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 求解空间中的运行时目标输入。pose 为 block/radian，mask 与 weights 必须是已解析的值；
 * 由定义构造外部输入时用 {@link #fromTarget(IkPose, TargetDefinition)} 复用定义默认值。
 *
 * @param pose 求解空间目标姿态：位置用 block，朝向为单位四元数
 * @param mask 已解析的任务通道选择
 * @param weights 已解析的各通道权重（有限且非负）
 */
public record IkTargetInput(
        /** 单位：position block、orientation 单位 quaternion。求解空间 pose，不含 Bone。 */
        IkPose pose,
        /** 单位：无。本输入的通道 mask；与 weights 一起至少激活一个正权重分量。 */
        IkTaskMask mask,
        /** 单位：无量纲。本输入的通道权重，必须有限非负。 */
        IkTaskWeights weights) {

    /**
     * 保存三个非空分量。通道是否激活由运行时在使用该输入时判定；
     * 仅构造本对象并不要求选中某个正权重分量。
     *
     * @param pose 求解空间目标姿态：位置用 block，朝向为单位四元数
     * @param mask 已解析的任务通道选择
     * @param weights 已解析的各通道权重（有限且非负）
     * @throws IllegalArgumentException 如果任一分量为 null
     */
    public IkTargetInput {
        if (pose == null) {
            throw new IllegalArgumentException("target input pose must not be null");
        }
        if (mask == null) {
            throw new IllegalArgumentException("target input mask must not be null");
        }
        if (weights == null) {
            throw new IllegalArgumentException("target input weights must not be null");
        }
    }

    /**
     * 单位：block/radian。用 definition 中解析后的 mask/weights 补齐运行时输入；
     * 目标本身仍由调用方给出求解空间 pose。
     *
     * @param pose 本次目标的求解空间姿态
     * @param target 提供已解析 mask 和 weights 的目标定义
     * @return 使用给定姿态与该定义通道配置的输入
     * @throws IllegalArgumentException 如果姿态或定义为 null
     */
    public static IkTargetInput fromTarget(IkPose pose, TargetDefinition target) {
        if (target == null) {
            throw new IllegalArgumentException("target definition must not be null");
        }
        return new IkTargetInput(pose, target.mask(), target.weights());
    }
}

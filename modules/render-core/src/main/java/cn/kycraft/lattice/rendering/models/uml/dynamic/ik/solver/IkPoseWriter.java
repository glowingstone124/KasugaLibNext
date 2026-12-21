package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * 候选 IK 校正的写入接口。求解器通过此接口提交临时变换，由运行时校验候选后决定是否写回宿主。
 */
public interface IkPoseWriter {

    /**
     * 写入求解链所拥有骨骼的一项局部校正。实现复制输入变换，调用方可继续复用原对象。
     *
     * @param bone 此求解链拥有的骨骼
     * @param correction 有限的局部变换，位置使用方块，角度使用弧度
     */
    void setCorrection(Bone bone, Transform correction);

    /**
     * 更新驱动骨骼及其受影响后代的正向运动学姿态，并刷新受影响的姿态继承依赖。
     *
     * @param driver 开始刷新的驱动骨骼
     */
    void refreshFrom(Bone driver);
}

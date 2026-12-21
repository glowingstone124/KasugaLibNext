package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.solver;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * 候选姿态的只读访问。所有 read 方法把结果写入调用方提供的 destination 并返回它；
 * 不得暴露内部可变 Transform、Bone.transform、共享 Skeleton 或公开可变 map。
 *
 * <p>absolute 是候选 scratch 刷新后的求解空间绝对姿态；baseLocal/bindLocal/correction 是本步
 * 冻结输入或候选 correction 的防御副本。</p>
 */
public interface IkPoseAccess {

    /**
     * 读取候选姿态中骨骼在求解空间的绝对变换。
     *
     * @param bone 要读取的骨骼
     * @param destination 接收变换值的可变对象
     * @return 写入后的 {@code destination}
     */
    Transform readAbsolute(Bone bone, Transform destination);

    /**
     * 读取本轮求值的动画局部输入变换。
     *
     * @param bone 要读取的骨骼
     * @param destination 接收变换值的可变对象
     * @return 写入后的 {@code destination}
     */
    Transform readBaseLocal(Bone bone, Transform destination);

    /**
     * 读取骨骼的局部绑定变换。
     *
     * @param bone 要读取的骨骼
     * @param destination 接收变换值的可变对象
     * @return 写入后的 {@code destination}
     */
    Transform readBindLocal(Bone bone, Transform destination);

    /**
     * 读取候选姿态中的局部 IK 校正变换。
     *
     * @param bone 要读取的骨骼
     * @param destination 接收变换值的可变对象
     * @return 写入后的 {@code destination}
     */
    Transform readCorrection(Bone bone, Transform destination);
}

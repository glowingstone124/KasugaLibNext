package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * DOF 参考基准，替代 input/bind 文本值。机械 joint 默认 BIND 零位，legacy/free/fixed 默认 INPUT。
 */
public enum JointReference {
    /** Uses the incoming pose as the joint's zero reference. */
    INPUT,
    /** Uses the skeleton's bind pose as the joint's zero reference. */
    BIND
}

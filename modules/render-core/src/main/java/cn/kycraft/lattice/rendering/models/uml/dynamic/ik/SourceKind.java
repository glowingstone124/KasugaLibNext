package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 目标来源种类，替代原稿的 source.kind 字段。定义只保存 kind，不持有 Skeleton 或 Bone。
 */
public enum SourceKind {
    /** Follows a bound skeleton bone, optionally mixing in constant pose channels. */
    BONE,
    /** Uses a configured pose relative to the rig root's parent frame. */
    CONSTANT,
    /** Uses a target supplied at runtime, with an optional configured fallback pose. */
    EXTERNAL
}

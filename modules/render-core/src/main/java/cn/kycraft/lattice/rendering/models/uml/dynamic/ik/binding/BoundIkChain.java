package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.ChainDefinition;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

/**
 * 一条已绑定到具体 Skeleton 的链。只保存不可变身份与顺序视图：原始 {@link ChainDefinition}、
 * 有效 chain ID、root/link/effector 的 Bone 引用，以及可选的 BONE 目标来源 Bone。
 *
 * <p>该类型仅在同一 Skeleton 版本内有效，不缓存姿态或求解 scratch。列表在构造时防御复制，
 * Bone 引用按身份保留；不是求解器状态容器，也不得被用来回写共享定义。</p>
 *
 * <p>直接构造不遍历骨架。正常的 binder 另外检查骨骼父子关系和目标来源；此记录持有的是解析后的骨骼身份，不是骨骼姿态快照。</p>
 *
 * @param definition 原始链定义
 * @param id 应用绑定前缀后的有效链 ID
 * @param root 链根骨骼，须与 links 第一项是同一对象
 * @param links 从根到末端的驱动骨骼；保留对象身份及顺序
 * @param effector 末端测量骨骼
 * @param targetSource 绑定出的骨骼来源；无骨骼来源或传入 null 时为空
 */
public record BoundIkChain(
        /** 单位：无。不可变原始链定义（role 形式，不含 Bone）。 */
        ChainDefinition definition,
        /** 单位：无。应用 {@link IkBindOptions#chainPrefix()} 后的有效 chain ID。 */
        String id,
        /** 单位：无。链根 Bone；等于有序 links 的首项。 */
        Bone root,
        /** 单位：无。base→tip 顺序的驱动 link Bone；构造时防御复制为不可变列表。 */
        List<Bone> links,
        /** 单位：无。末端测量 Bone；是最后一项 link 的直接子 Bone。 */
        Bone effector,
        /** 单位：无。BONE 目标来源解析后的 Bone；CONSTANT/EXTERNAL 目标为空。 */
        Optional<Bone> targetSource) {

    /**
     * 复制链节列表，保留具体骨骼身份；未提供目标骨时存为空。
     *
     * @param definition 原始链定义
     * @param id 应用绑定前缀后的有效链 ID
     * @param root 链根骨骼，须与 links 第一项是同一对象
     * @param links 从根到末端的驱动骨骼；保留对象身份及顺序
     * @param effector 末端测量骨骼
     * @param targetSource 绑定出的骨骼来源；无骨骼来源或传入 null 时为空
     * @throws NullPointerException 如果定义、根骨骼、末端、链节列表或其中元素为 null
     * @throws IllegalArgumentException 如果 ID 缺失/空白、链节为空，或根不是首个链节对象
     */
    public BoundIkChain {
        Objects.requireNonNull(definition, "definition");
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(effector, "effector");
        links = List.copyOf(Objects.requireNonNull(links, "links"));
        if (links.isEmpty()) {
            throw new IllegalArgumentException("links must not be empty");
        }
        if (links.get(0) != root) {
            throw new IllegalArgumentException("root must be the first link Bone");
        }
        targetSource = targetSource == null ? Optional.empty() : targetSource;
        if (targetSource.isPresent() && targetSource.get() == null) {
            throw new IllegalArgumentException("targetSource must not contain null");
        }
    }

    /**
     * 单位：无。是否存在可解析的 BONE 目标来源。
     *
     * @return 此链带有已解析的目标来源骨骼时为 true
     */
    public boolean hasTargetSource() {
        return targetSource.isPresent();
    }
}

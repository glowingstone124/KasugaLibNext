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
     * 创建到具体骨架的链绑定。复制有序链节列表，保留各骨骼的对象身份。
     *
     * @param definition 原始链定义
     * @param id 应用绑定前缀后的非空白链 ID
     * @param root 链根骨骼，与链节列表第一项为同一对象
     * @param links 按根到末梢排列的非空链节列表
     * @param effector 用于测量末端姿态的骨骼
     * @param targetSource 已解析的骨骼目标；{@code null} 视为空
     * @throws NullPointerException 若定义、根骨骼、末端骨骼、链节列表或任一链节为 {@code null}
     * @throws IllegalArgumentException 若 ID 缺失或空白、链节列表为空，或首项不是根骨骼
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
     * 检查本绑定是否含有已解析的骨骼目标来源。
     *
     * @return 存在骨骼目标来源时为 {@code true}
     */
    public boolean hasTargetSource() {
        return targetSource.isPresent();
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;

/**
 * 一个不可变定义绑定到具体 Skeleton 后的结果。保存原始定义、精确 Skeleton、防御复制的
 * role→Bone 映射，以及按定义顺序排列的有效链。该对象与 Skeleton 版本同寿命，不保存姿态、
 * 求解 scratch 或可变缓存；同构模型共享定义，但每个 Skeleton 各自拥有一个实例。
 *
 * <p>通过 {@link IkRigBinder} 绑定会验证角色键集合、骨骼归属、层级和链依赖。直接构造此值只复制给定集合、保留骨骼引用并检查有效链 ID 不重复，不代替绑定过程。</p>
 *
 * @param definition 提供角色和链的原始 IK 资产
 * @param skeleton 与本绑定关联的具体骨架对象
 * @param roleBindings 角色到骨骼对象的只读映射；不复制骨骼本身
 * @param chains 只读绑定链列表，保留传入顺序；binder 按资产的链顺序提供
 */
public record BoundIkRig(
        /** 单位：无。原始不可变定义；绑定不修改它。 */
        IkAssetDefinition definition,
        /** 单位：无。本结果精确对应的 Skeleton 实例。 */
        Skeleton skeleton,
        /** 单位：无。role→Bone 的不可变副本；key 集合等于 definition.roles()。 */
        Map<String, Bone> roleBindings,
        /** 单位：无。按 definition.chains() 顺序排列的不可变绑定链。 */
        List<BoundIkChain> chains) {

    /**
     * 保存定义与骨架引用并复制绑定集合。此构造器不会重新绑定或验证骨架层级。
     *
     * @param definition 提供角色和链的原始 IK 资产
     * @param skeleton 与本绑定关联的具体骨架对象
     * @param roleBindings 角色到骨骼对象的只读映射；不复制骨骼本身
     * @param chains 只读绑定链列表，保留传入顺序；binder 按资产的链顺序提供
     * @throws NullPointerException 如果实参、映射的键值或链列表元素为 null
     * @throws IllegalArgumentException 如果两条链的有效 ID 相同
     */
    public BoundIkRig {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(skeleton, "skeleton");
        roleBindings = Map.copyOf(Objects.requireNonNull(roleBindings, "roleBindings"));
        chains = List.copyOf(Objects.requireNonNull(chains, "chains"));
        Set<String> ids = new HashSet<>();
        for (BoundIkChain chain : chains) {
            if (chain == null) {
                throw new IllegalArgumentException("chains must not contain null elements");
            }
            if (!ids.add(chain.id())) {
                throw new IllegalArgumentException("duplicate effective chain id: " + chain.id());
            }
        }
    }

    /**
     * 单位：无。按有效 chain ID（含 options 前缀）查找；未知 ID 返回空 Optional。
     *
     * @param effectiveId 有效链 ID（含前缀）
     * @return 匹配的绑定链；ID 为 null 或不存在时为空
     */
    public Optional<BoundIkChain> chain(String effectiveId) {
        if (effectiveId == null) {
            return Optional.empty();
        }
        for (BoundIkChain chain : chains) {
            if (chain.id().equals(effectiveId)) {
                return Optional.of(chain);
            }
        }
        return Optional.empty();
    }
}

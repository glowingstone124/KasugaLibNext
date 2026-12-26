package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * Legacy-compatible 两支位置闭合定义；字段构造后不变、可跨模型共享、不含 Bone，绑定后不得回改。
 * tolerance 为 block，pivot/分支独立性由 binder 检查。
 *
 * <p>单独构造本记录时只校验 ID、迭代次数和容差；两条引用须指向不同的现有链，由资产校验。绑定再验证两支链是否适合组成闭合组。</p>
 *
 * @param id 该双链闭合组的 ID
 * @param firstChainId 第一条分支链的定义 ID
 * @param secondChainId 第二条分支链的定义 ID
 * @param iterations 大于零的闭合迭代上限
 * @param tolerance 有限且大于零的闭合容差，单位为 block
 */
public record DiamondDefinition(
        /** 单位：无。非空唯一 diamond ID。 */
        String id,
        /** 单位：无。必须引用已有第一条 chain。 */
        String firstChainId,
        /** 单位：无。必须引用与 firstChainId 不同的已有第二条 chain。 */
        String secondChainId,
        /** 单位：次。必须为正，求解不修改定义。 */
        int iterations,
        /** 单位：block。有限正闭合容差，所有模型共享 canonical 数值。 */
        float tolerance) {

    /**
     * 保存两个链引用，校验标识符与正的求解限额。
     *
     * @param id 该双链闭合组的 ID
     * @param firstChainId 第一条分支链的定义 ID
     * @param secondChainId 第二条分支链的定义 ID
     * @param iterations 大于零的闭合迭代上限
     * @param tolerance 有限且大于零的闭合容差，单位为 block
     * @throws IllegalArgumentException 如果 ID 为 null/空白，迭代次数非正，或容差非有限正数
     */
    public DiamondDefinition {
        id = IkValidation.requireIdentifier(id, "diamond.id");
        firstChainId = IkValidation.requireIdentifier(firstChainId, "diamond.firstChainId");
        secondChainId = IkValidation.requireIdentifier(secondChainId, "diamond.secondChainId");
        /** 单位：次。闭合迭代至少一次。 */
        if (iterations <= 0) {
            throw new IllegalArgumentException("diamond iterations must be positive");
        }
        /** 单位：block。容差有限且大于零。 */
        if (!Float.isFinite(tolerance) || tolerance <= 0f) {
            throw new IllegalArgumentException("diamond tolerance must be finite and positive");
        }
    }
}

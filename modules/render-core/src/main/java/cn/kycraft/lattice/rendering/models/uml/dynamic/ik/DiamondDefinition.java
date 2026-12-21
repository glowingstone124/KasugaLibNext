package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * Legacy-compatible 两支位置闭合定义；字段构造后不变、可跨模型共享、不含 Bone，绑定后不得回改。
 * tolerance 为 block，pivot/分支独立性由 binder 检查。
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
     * Creates a two-branch closure definition. The containing {@link IkAssetDefinition}
     * validates that both chain identifiers resolve to distinct chains.
     *
     * @param id nonblank closure identifier
     * @param firstChainId nonblank identifier of the first chain
     * @param secondChainId nonblank identifier of the second chain
     * @param iterations positive number of closure iterations
     * @param tolerance finite positive closure tolerance in blocks
     * @throws IllegalArgumentException if an identifier is null or blank, iterations is not
     *         positive, or tolerance is not finite and positive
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

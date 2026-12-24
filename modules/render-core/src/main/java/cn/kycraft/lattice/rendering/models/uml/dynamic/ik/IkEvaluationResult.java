package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 一次 evaluate 的只读结果集合：按有效 chain ID 保存 {@link IkSolveResult}。
 * 不包含资源 revision；结果为不可变副本。
 *
 * @param results 按有效链 ID 或 diamond ID 索引的本次求解结果
 */
public record IkEvaluationResult(
        /** 单位：无。有效 chain ID → 结果；不可变副本。 */
        Map<String, IkSolveResult> results) {

    /**
     * 复制本次求解的结果映射；后续对传入映射的修改不会改变本结果。
     *
     * @param results 按有效链 ID 或 diamond ID 索引的本次求解结果
     * @throws NullPointerException 如果传入的映射为 null
     * @throws IllegalArgumentException 如果某个键或值为 null
     */
    public IkEvaluationResult {
        Objects.requireNonNull(results, "results");
        for (Map.Entry<String, IkSolveResult> entry : results.entrySet()) {
            if (entry.getKey() == null) {
                throw new IllegalArgumentException("results must not contain a null chain id");
            }
            if (entry.getValue() == null) {
                throw new IllegalArgumentException("results must not contain a null result");
            }
        }
        results = Map.copyOf(results);
    }

    /**
     * 单位：无。按有效 chain ID 查找结果。
     *
     * @param chainId 有效链或 diamond 的 ID
     * @return 对应结果；ID 为 null 或未记录时返回空
     */
    public Optional<IkSolveResult> result(String chainId) {
        return chainId == null ? Optional.empty() : Optional.ofNullable(results.get(chainId));
    }
}

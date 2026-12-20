package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable lookup of results from one IK evaluation.
 *
 * @param results results keyed by effective chain or diamond identifier
 */
public record IkEvaluationResult(
        Map<String, IkSolveResult> results) {

    /**
     * Takes an immutable copy of the results.
     *
     * @throws NullPointerException if the map is null
     * @throws IllegalArgumentException if a key or result is null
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
     * Looks up the completed evaluation result for an effective identifier.
     *
     * @param chainId effective chain or diamond identifier
     * @return the result, or empty for null or an unknown identifier
     */
    public Optional<IkSolveResult> result(String chainId) {
        return chainId == null ? Optional.empty() : Optional.ofNullable(results.get(chainId));
    }
}

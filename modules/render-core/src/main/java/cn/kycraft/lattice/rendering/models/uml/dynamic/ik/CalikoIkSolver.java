package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Deprecated compatibility shell: result record and diagnostics only; execution belongs to IkRuntime.
 *
 * @deprecated use {@link IkRuntime} for evaluation and typed solve results
 */
@Deprecated
public final class CalikoIkSolver {
    /**
     * Compatibility projection of a measured position result. For values published by a
     * skeleton instance, the residual is the position error in blocks; the flag is true
     * only when the corresponding runtime status was {@link IkSolveStatus#SATISFIED}.
     * Constructing this record does not validate or recompute either value.
     *
     * @param residual legacy position residual in blocks when supplied by a skeleton instance
     * @param satisfied whether the corresponding runtime result satisfied its active tolerances
     */
    public record SolveResult(float residual, boolean satisfied) {}

    private final Supplier<Map<String, SolveResult>> results;

    private CalikoIkSolver(Supplier<Map<String, SolveResult>> results) {
        this.results = Objects.requireNonNull(results);
    }

    /**
     * Retains the generated SkeletonInstance.getIkSolver() return type without a second solver.
     *
     * @param results supplier consulted each time {@link #results()} is read
     * @return a facade over the supplied results, without constructing a solver
     * @throws NullPointerException if the supplier is null
     */
    public static CalikoIkSolver facade(Supplier<Map<String, SolveResult>> results) {
        return new CalikoIkSolver(results);
    }

    /**
     * Returns the current result map from the supplier without running IK or copying it.
     * The skeleton-instance facade supplies a read-only live view of eligible legacy results
     * with a measured position residual. A custom supplier controls its own map.
     *
     * @return the map returned by the supplier on this call
     */
    public Map<String, SolveResult> results() { return results.get(); }
}

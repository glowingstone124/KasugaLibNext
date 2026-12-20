package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.List;
import java.util.Objects;
import java.util.OptionalDouble;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec.IkDiagnostic;

/**
 * Outcome for one chain or diamond in an IK evaluation. When measured,
 * residuals describe the actual applied or retained pose for the current goal.
 *
 * @param positionResidualBlocks position error in blocks, or empty if unavailable
 * @param orientationResidualRadians orientation error in radians, or empty if unavailable
 * @param iterationsUsed outer solver passes actually performed
 * @param workUnitsReserved solver work units reserved against the evaluation budget
 * @param status final solve status
 * @param poseDisposition how the evaluation handled the host pose
 * @param diagnostics immutable list of diagnostic details
 */
public record IkSolveResult(
        OptionalDouble positionResidualBlocks,
        OptionalDouble orientationResidualRadians,
        int iterationsUsed,
        int workUnitsReserved,
        IkSolveStatus status,
        IkPoseDisposition poseDisposition,
        List<IkDiagnostic> diagnostics) {

    /**
     * Validates the residuals and counters and snapshots the diagnostics.
     *
     * @throws IllegalArgumentException if a residual optional is null, a supplied
     *         residual is negative or non-finite, a counter is negative, or a
     *         disabled, missing, unsupported, or invalid task carries a residual
     * @throws NullPointerException if status, pose disposition, or the diagnostics
     *         list or one of its entries is null
     */
    public IkSolveResult {
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(poseDisposition, "poseDisposition");
        requireResidual(positionResidualBlocks, "positionResidualBlocks");
        requireResidual(orientationResidualRadians, "orientationResidualRadians");
        if (iterationsUsed < 0) {
            throw new IllegalArgumentException("iterationsUsed must be non-negative");
        }
        if (workUnitsReserved < 0) {
            throw new IllegalArgumentException("workUnitsReserved must be non-negative");
        }
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        for (IkDiagnostic diagnostic : diagnostics) {
            if (diagnostic == null) {
                throw new IllegalArgumentException("diagnostics must not contain null elements");
            }
        }
        if (isNoTask(status) && (positionResidualBlocks.isPresent() || orientationResidualRadians.isPresent())) {
            throw new IllegalArgumentException(status + " must not carry task residuals");
        }
    }

    /**
     * Creates an outcome with no measured residuals and zero work counters.
     *
     * @param status status to report
     * @param disposition how the host pose was handled
     * @param diagnostics diagnostic details to snapshot
     * @return the outcome with both residuals empty and both counters zero
     */
    public static IkSolveResult noTask(IkSolveStatus status, IkPoseDisposition disposition,
            List<IkDiagnostic> diagnostics) {
        return new IkSolveResult(OptionalDouble.empty(), OptionalDouble.empty(), 0, 0,
                status, disposition, diagnostics);
    }

    private static boolean isNoTask(IkSolveStatus status) {
        return status == IkSolveStatus.DISABLED
                || status == IkSolveStatus.NO_TARGET
                || status == IkSolveStatus.UNSUPPORTED
                || status == IkSolveStatus.INVALID_INPUT;
    }

    private static void requireResidual(OptionalDouble residual, String name) {
        if (residual == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
        if (residual.isPresent() && (!Double.isFinite(residual.getAsDouble()) || residual.getAsDouble() < 0d)) {
            throw new IllegalArgumentException(name + " must be finite and non-negative when present");
        }
    }
}

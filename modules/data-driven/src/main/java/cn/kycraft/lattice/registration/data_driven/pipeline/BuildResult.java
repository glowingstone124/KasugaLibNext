package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.context.JsonRegistryGroup;

import javax.annotation.Nullable;
import java.util.List;
import java.util.Objects;

/**
 * Result of applying one prepared session to a registration target.
 *
 * @param hostModId owning host mod id
 * @param status final application status
 * @param rootGroup root registration group, when one was built
 * @param diagnostics collected build diagnostics
 * @param finalizerResults results returned by build finalizers
 * @param cause failure cause, when application failed
 */
public record BuildResult(
        String hostModId,
        Status status,
        @Nullable JsonRegistryGroup rootGroup,
        List<BuildDiagnostic> diagnostics,
        List<Object> finalizerResults,
        @Nullable Throwable cause
) {
    /**
     * Creates a successful or rejected result without a failure cause.
     *
     * @param hostModId owning host mod id
     * @param status final application status
     * @param rootGroup root registration group, when one was built
     * @param diagnostics collected build diagnostics
     * @param finalizerResults results returned by build finalizers
     */
    public BuildResult(
            String hostModId,
            Status status,
            @Nullable JsonRegistryGroup rootGroup,
            List<BuildDiagnostic> diagnostics,
            List<Object> finalizerResults
    ) {
        this(hostModId, status, rootGroup, diagnostics, finalizerResults, null);
    }

    /** Applies null checks and defensive copies to a build result. */
    public BuildResult {
        Objects.requireNonNull(hostModId, "hostModId");
        Objects.requireNonNull(status, "status");
        diagnostics = List.copyOf(diagnostics);
        finalizerResults = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(finalizerResults));
    }

    /**
     * Reports whether the session completed with the applied status.
     *
     * @return {@code true} when the session was applied
     */
    public boolean successful() {
        return status == Status.APPLIED;
    }

    /**
     * Reports whether the session was applied.
     *
     * @return {@code true} when the status is {@link Status#APPLIED}
     */
    public boolean applied() {
        return status == Status.APPLIED;
    }

    /** Final outcome of applying the prepared registration session. */
    public enum Status {
        /** Validation rejected the session before application. */
        REJECTED,
        /** The session was applied successfully. */
        APPLIED,
        /** Application failed after preparation. */
        FAILED
    }
}

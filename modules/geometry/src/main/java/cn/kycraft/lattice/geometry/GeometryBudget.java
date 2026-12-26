package cn.kycraft.lattice.geometry;

import java.util.Objects;

/**
 * Immutable resource limits for shape normalization and CSG.
 *
 * <p>Depth counts nested shape operations. Work is a deterministic estimate of compressed-grid and
 * boundary processing. Fragments count the actual non-overlapping boxes in a result.</p>
 */
public final class GeometryBudget {
    /** Default maximum operation nesting, with leaf shapes at depth zero. */
    public static final int DEFAULT_MAX_DEPTH = 64;
    /** Default maximum number of estimated work units. */
    public static final long DEFAULT_MAX_WORK = 4_000_000L;
    /** Default maximum number of result box fragments. */
    public static final int DEFAULT_MAX_FRAGMENTS = 4096;

    private static final GeometryBudget DEFAULT =
            new GeometryBudget(DEFAULT_MAX_DEPTH, DEFAULT_MAX_WORK, DEFAULT_MAX_FRAGMENTS);

    private final int maxDepth;
    private final long maxWork;
    private final int maxFragments;

    /**
     * Creates independent limits on nesting, estimated work and output size.
     *
     * @param maxDepth nonnegative maximum nesting depth
     * @param maxWork positive maximum estimated work units
     * @param maxFragments positive maximum number of result boxes
     * @throws IllegalArgumentException if any limit is outside the allowed range
     */
    public GeometryBudget(int maxDepth, long maxWork, int maxFragments) {
        if (maxDepth < 0) {
            throw new IllegalArgumentException("maxDepth must be non-negative");
        }
        if (maxWork <= 0) {
            throw new IllegalArgumentException("maxWork must be positive");
        }
        if (maxFragments <= 0) {
            throw new IllegalArgumentException("maxFragments must be positive");
        }
        this.maxDepth = maxDepth;
        this.maxWork = maxWork;
        this.maxFragments = maxFragments;
    }

    /**
     * Returns the shared policy used by shape operations without an explicit budget.
     *
     * @return immutable limits using {@link #DEFAULT_MAX_DEPTH}, {@link #DEFAULT_MAX_WORK} and
     *         {@link #DEFAULT_MAX_FRAGMENTS}
     */
    public static GeometryBudget standard() {
        return DEFAULT;
    }

    /**
     * Returns the maximum Boolean-operation nesting; zero admits leaf shapes only.
     *
     * @return inclusive nesting limit, with leaves at depth zero
     */
    public int maxDepth() {
        return maxDepth;
    }

    /**
     * Returns the maximum estimated work for one evaluation. Grid and boundary processing
     * consume work units rather than elapsed time.
     *
     * @return inclusive limit in deterministic work units
     */
    public long maxWork() {
        return maxWork;
    }

    /**
     * Returns the output-size limit applied to the normalized result.
     *
     * @return maximum number of non-overlapping boxes admitted in one result
     */
    public int maxFragments() {
        return maxFragments;
    }

    void checkDepth(int depth) {
        if (depth > maxDepth) {
            throw new GeometryBudgetException(Limit.DEPTH, depth, maxDepth, "shape operation");
        }
    }

    void checkFragments(int fragments) {
        if (fragments > maxFragments) {
            throw new GeometryBudgetException(Limit.FRAGMENTS, fragments, maxFragments,
                    "shape result");
        }
    }

    GeometryWork startWork() {
        return new GeometryWork(this);
    }

    void checkWork(long requested) {
        if (requested > maxWork) {
            throw new GeometryBudgetException(Limit.WORK, requested, maxWork, "shape operation");
        }
    }

    /**
     * Compares all three configured limits.
     *
     * @param other object to compare with this budget
     * @return true for a budget with the same depth, work and fragment limits
     */
    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof GeometryBudget budget)) return false;
        return maxDepth == budget.maxDepth
                && maxWork == budget.maxWork
                && maxFragments == budget.maxFragments;
    }

    /**
     * Hashes the depth, work and fragment limits used by {@link #equals(Object)}.
     *
     * @return hash code for this budget's three limits
     */
    @Override
    public int hashCode() {
        return Objects.hash(maxDepth, maxWork, maxFragments);
    }

    /**
     * Reports the configured depth, work and fragment limits together.
     *
     * @return named limit values for diagnostics
     */
    @Override
    public String toString() {
        return "GeometryBudget[maxDepth=" + maxDepth + ", maxWork=" + maxWork
                + ", maxFragments=" + maxFragments + ']';
    }

    /** The geometry resource whose configured maximum was exceeded. */
    public enum Limit {
        /** Shape operation nesting depth. */
        DEPTH,
        /** Estimated geometry-processing work. */
        WORK,
        /** Non-overlapping boxes in the result. */
        FRAGMENTS
    }
}

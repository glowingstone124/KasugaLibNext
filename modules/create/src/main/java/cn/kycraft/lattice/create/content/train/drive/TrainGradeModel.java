package cn.kycraft.lattice.create.content.train.drive;

import java.util.Objects;

/**
 * Route-prediction policy for the declared backend. Grades use rise per horizontal run
 * in permille along the forward direction. A positive result assists deceleration.
 * @param backend policy for converting grade to predicted deceleration
 * @param downwardGravityMps2 magnitude of external downward gravity in metres per second squared;
 *        zero for the Create, Lattice and unsupported policies
 */
public record TrainGradeModel(Backend backend, double downwardGravityMps2) {
    /**
     * Policy used to turn an observed route grade into a deceleration contribution.
     */
    public enum Backend {
        /** Reports zero grade contribution for this prediction path. */
        CREATE,
        /** Uses the fixed Lattice grade model. */
        LATTICE,
        /** Applies externally supplied vertical gravity on both uphill and downhill grades. */
        SIMURAIL,
        /** Applies only nonpositive contributions from external gravity. */
        LOCONAUTICS,
        /** Marks a snapshot for which a numeric grade contribution is unavailable. */
        UNSUPPORTED
    }
    /**
     * Captures a prediction backend and its downward-gravity magnitude.
     * @param backend prediction policy
     * @param downwardGravityMps2 finite, nonnegative gravity; zero for non-external policies
     * @throws NullPointerException if the backend is null
     * @throws IllegalArgumentException if gravity is invalid or a non-external policy receives a nonzero magnitude
     */
    public TrainGradeModel {
        Objects.requireNonNull(backend);
        if (!Double.isFinite(downwardGravityMps2) || downwardGravityMps2 < 0
                || (backend == Backend.LATTICE || backend == Backend.CREATE || backend == Backend.UNSUPPORTED)
                && downwardGravityMps2 != 0) throw new IllegalArgumentException("gravity snapshot");
    }
    /**
     * Selects the Create prediction policy.
     * @return a supported model reporting zero grade contribution
     */
    public static TrainGradeModel create() { return new TrainGradeModel(Backend.CREATE, 0); }
    /**
     * Selects Lattice’s built-in grade law.
     * @return a supported model using fixed native gravity
     */
    public static TrainGradeModel lattice() { return new TrainGradeModel(Backend.LATTICE, 0); }
    /**
     * Marks a prediction input that cannot supply grade deceleration.
     * @return the unsupported policy with zero stored magnitude
     */
    public static TrainGradeModel unsupported() { return new TrainGradeModel(Backend.UNSUPPORTED, 0); }
    /**
     * Tests whether a finite grade can be submitted to this policy.
     * @return true for every backend except {@link Backend#UNSUPPORTED}
     */
    public boolean supported() { return backend != Backend.UNSUPPORTED; }

    /**
     * Captures a downward vertical acceleration for an external backend. Zero acceleration is a supported snapshot.
     * @param backend either the SimuRail or Loconautics policy
     * @param x gravity component along X, in metres per second squared
     * @param y gravity component along Y, in metres per second squared
     * @param z gravity component along Z, in metres per second squared
     * @return a model holding minus Y, or the unsupported policy for nonfinite, horizontal or upward input
     * @throws IllegalArgumentException if the backend is not one of the two external policies
     */
    public static TrainGradeModel vertical(Backend backend, double x, double y, double z) {
        if (backend != Backend.SIMURAIL && backend != Backend.LOCONAUTICS)
            throw new IllegalArgumentException("external backend");
        return !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || x != 0 || z != 0 || y > 0
                ? unsupported() : new TrainGradeModel(backend, -y);
    }

    /**
     * Predicts grade-related deceleration. SimuRail projects gravity onto the grade;
     * Loconautics keeps only the nonpositive part of that projection.
     * @param uphillGradePermille finite forward rise divided by horizontal run, scaled by 1,000
     * @return signed deceleration in metres per second squared for this policy
     * @throws IllegalArgumentException if the grade is nonfinite
     * @throws IllegalStateException if this policy is unsupported and the input grade is finite
     */
    public double contribution(double uphillGradePermille) {
        if (!Double.isFinite(uphillGradePermille)) throw new IllegalArgumentException("grade");
        if (!supported()) throw new IllegalStateException("unsupported grade backend");
        if (backend == Backend.CREATE) return 0;
        if (backend == Backend.LATTICE) return TrainDynamicsSystem.gradeDecelerationMps2(uphillGradePermille);
        double ratio = uphillGradePermille / 1000;
        double value = downwardGravityMps2 * (ratio / Math.hypot(1, ratio));
        return backend == Backend.LOCONAUTICS ? Math.min(0, value) : value;
    }

}

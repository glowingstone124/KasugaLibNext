package cn.kycraft.lattice.rendering.models.uml.math;

import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.PendingTransform;
import cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop.TransformLimitation;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

import java.util.Random;
import java.util.concurrent.TimeUnit;

/** Measures one conversion per operation. Inputs and writable destinations belong to the worker. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
public class TransformConversionBenchmark {
    private final Transform[] transforms = new Transform[1024];
    private final Transform[] affine = new Transform[transforms.length];
    private final PendingTransform pendingDestination = new PendingTransform();
    private final PendingTransform[] poses = new PendingTransform[transforms.length];
    private final TransformLimitation limits = new TransformLimitation();
    private AffineDecomposition affineDestination;
    private final Transform output = new Transform();
    private int cursor;

    /** Choose ordinary positive scales or a mix including reflections, collapsed axes and poles. */
    @Param({"regular", "mixed"})
    public String workload;

    /** Prepare both input streams outside the timed loop. Only the affine stream includes shear. */
    @Setup
    public void setup() {
        Random random = new Random(150);
        boolean mixed = workload.equals("mixed");
        for (int i = 0; i < transforms.length; i++) {
            float x = random.nextFloat(-3, 3);
            float y = random.nextFloat(-3, 3);
            float z = random.nextFloat(-3, 3);
            float sx = random.nextFloat(0.2f, 3);
            float sy = random.nextFloat(0.2f, 3);
            float sz = random.nextFloat(0.2f, 3);
            if (mixed) {
                switch (i % 8) {
                    case 0 -> sx = 0;
                    case 1 -> sy = 0;
                    case 2 -> sx = sy = 0;
                    case 3 -> sz = -sz;
                    case 4 -> sx = -sx;
                    case 5 -> y = (float) (Math.PI / 2);
                }
            }
            Transform input = new Transform().translate(2, -3, 4).rotate(x, y, z, false).scale(sx, sy, sz);
            transforms[i] = input;
            poses[i] = PendingTransform.fromTransform(input);
            affine[i] = mixed && i % 3 == 0 ? input.copy().rotate(0.2f, -0.4f, 0.1f, false) : input;
        }
        affineDestination = AffineDecomposition.from(affine[0].transform());
    }

    private int next() {
        return cursor++ & (transforms.length - 1);
    }

    /** Apply a precomputed pose with limits to the same local transform as a model tick. */
    @Benchmark
    public Transform process() {
        return poses[next()].process(output.setIdentity(), limits);
    }

    /** Extract into a new pending pose. */
    @Benchmark
    public PendingTransform pending() {
        return PendingTransform.fromTransform(transforms[next()]);
    }

    /** Extract into a new affine decomposition. */
    @Benchmark
    public AffineDecomposition affine() {
        return AffineDecomposition.from(affine[next()].transform());
    }

    /** Extract and reconstruct both matrices using the convenience TRS API. */
    @Benchmark
    public Transform pendingRoundTrip() {
        return PendingTransform.fromTransform(transforms[next()]).toTransform();
    }

    /** Extract and reconstruct both matrices using the convenience affine API. */
    @Benchmark
    public Transform affineRoundTrip() {
        return AffineDecomposition.from(affine[next()].transform()).toTransform();
    }

    /** Extract into the worker's existing pose. */
    @Benchmark
    public PendingTransform pendingReuse() {
        return pendingDestination.setFromTransform(transforms[next()]);
    }

    /** Extract into the worker's existing affine factors. */
    @Benchmark
    public AffineDecomposition affineReuse() {
        return affineDestination.set(affine[next()].transform());
    }

    /** Reuse both the pose and transform across calls. */
    @Benchmark
    public Transform pendingRoundTripReuse() {
        return pendingDestination.setFromTransform(transforms[next()]).toTransform(output);
    }

    /** Reuse both the factors and transform across calls. */
    @Benchmark
    public Transform affineRoundTripReuse() {
        return affineDestination.set(affine[next()].transform()).toTransform(output);
    }
}

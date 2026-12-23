package cn.kycraft.lattice.create.content.train.circuit;

import java.util.*;
import java.util.function.DoubleSupplier;

/** Analogue levels on one car. A driver is sampled on read; nothing is queued or replayed. */
public final class CircuitLines {
    public record Line(String name, double idle, boolean minimum) {
        public Line(String name) {
            this(name, 0, false);
        }
    }

    public static final Line SPEED = new Line("speed_blocks_per_tick", Double.NaN, false);
    public static final Line COMPRESSOR = new Line("compressor");
    public static final Line DISTRIBUTOR = new Line("distributor");
    public static final Line MASTER = new Line("master");
    public static final Line TRACTION = new Line("traction");
    public static final Line REVERSER = new Line("reverser");
    public static final Line TRAIN_BRAKE = new Line("train_brake");
    public static final Line INDEPENDENT_BRAKE = new Line("independent_brake");
    public static final Line EMERGENCY = new Line("emergency");
    public static final Line COMPRESSOR_ENABLE = new Line("compressor_enable", 1, true);
    public static final Line BRAKE_ENABLE = new Line("brake_enable", 1, true);
    public static final Line MAIN_TARGET = new Line("main_target_kpa", 900, true);
    public static final Line PIPE_TARGET = new Line("pipe_target_kpa", 500, true);
    public static final Line MAIN_PIPE = new Line("main_pipe_kpa");
    public static final Line MAIN_RESERVOIR = new Line("main_reservoir_kpa");
    public static final Line BRAKE_PIPE = new Line("brake_pipe_kpa");
    public static final Line EQUALIZING = new Line("equalizing_kpa");
    public static final Line AUXILIARY = new Line("auxiliary_kpa");
    public static final Line CYLINDER = new Line("cylinder_kpa");
    public static final Line PIPE_EMERGENCY = new Line("pipe_emergency");
    public static final Line COMPRESSOR_RUNNING = new Line("compressor_running");
    public static final Line APPLIED_BRAKE = new Line("applied_brake");

    private static final List<Line> STANDARD =
            List.of(
                    MASTER,
                    REVERSER,
                    TRACTION,
                    TRAIN_BRAKE,
                    INDEPENDENT_BRAKE,
                    EMERGENCY,
                    SPEED,
                    COMPRESSOR_ENABLE,
                    BRAKE_ENABLE,
                    COMPRESSOR,
                    DISTRIBUTOR,
                    COMPRESSOR_RUNNING,
                    PIPE_EMERGENCY,
                    APPLIED_BRAKE,
                    MAIN_TARGET,
                    PIPE_TARGET,
                    MAIN_PIPE,
                    MAIN_RESERVOIR,
                    BRAKE_PIPE,
                    EQUALIZING,
                    AUXILIARY,
                    CYLINDER);
    private final Map<Line, List<Provider>> sources = new LinkedHashMap<>();

    /** Standard contacts include open circuits. Extensions appear while connected. */
    public Set<Line> contacts() {
        var keys = new LinkedHashSet<>(STANDARD);
        keys.addAll(sources.keySet());
        return Collections.unmodifiableSet(keys);
    }

    public record Source(UUID id, String name) {}

    public List<Source> sources(Line line) {
        return sources.getOrDefault(line, List.of()).stream()
                .map(p -> p.source)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    public int providerCount(Line line) {
        return sources.getOrDefault(line, List.of()).size();
    }

    public final class Provider implements AutoCloseable {
        private final Line line;
        private final DoubleSupplier signal;

        private final Source source;

        private Provider(Line line, Source source, DoubleSupplier signal) {
            this.source = source;
            this.line = line;
            this.signal = Objects.requireNonNull(signal);
        }

        @Override
        public void close() {
            var drivers = sources.get(line);
            if (drivers != null && drivers.remove(this) && drivers.isEmpty()) sources.remove(line);
        }
    }

    public Provider provide(Line line, DoubleSupplier signal) {
        return provide(line, null, signal);
    }

    public Provider provide(Line line, Source owner, DoubleSupplier signal) {
        var driver = new Provider(line, owner, signal);
        sources.computeIfAbsent(line, ignored -> new ArrayList<>()).add(driver);
        return driver;
    }

    public int count(Line line) {
        var drivers = sources.get(line);
        if (drivers == null) return 0;
        int active = 0;
        for (var driver : drivers) if (driver.signal.getAsDouble() > 0) active++;
        return active;
    }

    public boolean driven(Line line) {
        return sources.containsKey(line);
    }

    public double read(Line line) {
        var drivers = sources.get(line);
        if (drivers == null) return line.idle();
        double value = Double.NaN;
        for (var driver : drivers) {
            double sample = driver.signal.getAsDouble();
            if (!Double.isFinite(sample)) continue;
            value =
                    Double.isNaN(value)
                            ? sample
                            : line.minimum() ? Math.min(value, sample) : Math.max(value, sample);
        }
        return Double.isNaN(value) ? line.idle() : value;
    }
}

package cn.kycraft.lattice.create.content.train.circuit;

import java.util.*;
import java.util.function.DoubleSupplier;

/**
 * Local analogue contacts read live supplier values; unlike the information bus, there is no
 * queue, retention or playback.
 */
public final class CircuitLines {
    /**
     * Identifies one numeric contact and how multiple finite driver samples combine.
     *
     * @param name contact name
     * @param idle fallback when no finite sample is available
     * @param minimum true to choose the least sample, false to choose the greatest
     */
    public record Line(String name, double idle, boolean minimum) {
        /**
         * Defines a contact with idle zero and maximum-value aggregation.
         *
         * @param name contact name
         */
        public Line(String name) {
            this(name, 0, false);
        }
    }

    /** Signed speed in blocks per tick; an undriven or unavailable reading is NaN. */
    public static final Line SPEED = new Line("speed_blocks_per_tick", Double.NaN, false);
    /** Contact for a compressor driver on this carriage. */
    public static final Line COMPRESSOR = new Line("compressor");
    /**
     * Contact for a brake distributor. The circuit tests whether a driver is connected, independently
     * of its numeric level.
     */
    public static final Line DISTRIBUTOR = new Line("distributor");
    /** Indicates that this carriage has an active selected cab. */
    public static final Line MASTER = new Line("master");
    /** Current traction command on this carriage. */
    public static final Line TRACTION = new Line("traction");
    /** Reverser position: forward is 1, reverse is -1 and neutral is 0. */
    public static final Line REVERSER = new Line("reverser");
    /** Local train-brake demand before measured actuator feedback. */
    public static final Line TRAIN_BRAKE = new Line("train_brake");
    /** Independent-brake command of this carriage. */
    public static final Line INDEPENDENT_BRAKE = new Line("independent_brake");
    /** Local circuit emergency output, 1 when asserted and 0 otherwise. */
    public static final Line EMERGENCY = new Line("emergency");
    /** Compressor-enable contact: defaults to 1 and selects the least supplied finite level. */
    public static final Line COMPRESSOR_ENABLE = new Line("compressor_enable", 1, true);
    /** Brake-enable contact: defaults to 1 and selects the least supplied finite level. */
    public static final Line BRAKE_ENABLE = new Line("brake_enable", 1, true);
    /**
     * Target for the main pneumatic supply in kPa; defaults to 900 and takes the lowest supplied
     * target.
     */
    public static final Line MAIN_TARGET = new Line("main_target_kpa", 900, true);
    /** Brake-pipe target pressure in kPa; defaults to 500 and takes the lowest supplied target. */
    public static final Line PIPE_TARGET = new Line("pipe_target_kpa", 500, true);
    /** Main-pipe pressure in kPa. */
    public static final Line MAIN_PIPE = new Line("main_pipe_kpa");
    /** Main-reservoir pressure in kPa. */
    public static final Line MAIN_RESERVOIR = new Line("main_reservoir_kpa");
    /** Brake-pipe pressure in kPa. */
    public static final Line BRAKE_PIPE = new Line("brake_pipe_kpa");
    /** Equalizing pressure in kPa. */
    public static final Line EQUALIZING = new Line("equalizing_kpa");
    /** Auxiliary-reservoir pressure in kPa. */
    public static final Line AUXILIARY = new Line("auxiliary_kpa");
    /** Brake-cylinder pressure in kPa. */
    public static final Line CYLINDER = new Line("cylinder_kpa");
    /** Pneumatic emergency indication from the pipe. */
    public static final Line PIPE_EMERGENCY = new Line("pipe_emergency");
    /** Compressor-running indication. */
    public static final Line COMPRESSOR_RUNNING = new Line("compressor_running");
    /**
     * Measured applied-brake fraction; the circuit clamps this level to the unit interval for force
     * feedback.
     */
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

    /**
     * Lists the standard contacts, including open ones, and every currently connected extension
     * contact.
     *
     * @return an unmodifiable snapshot in contact insertion order
     */
    public Set<Line> contacts() {
        var keys = new LinkedHashSet<>(STANDARD);
        keys.addAll(sources.keySet());
        return Collections.unmodifiableSet(keys);
    }

    /**
     * Identifies a named driver for diagnostics; anonymous registrations need not supply one.
     *
     * @param id driver identity
     * @param name display name
     */
    public record Source(UUID id, String name) {}

    /**
     * Lists distinct non-null diagnostic owners; several providers can share the same owner.
     *
     * @param line contact to inspect
     * @return an unmodifiable list of named owners
     */
    public List<Source> sources(Line line) {
        return sources.getOrDefault(line, List.of()).stream()
                .map(p -> p.source)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
    }

    /**
     * Counts registered providers without reading their signals.
     *
     * @param line contact to inspect
     * @return the number of open registrations, including idle or anonymous drivers
     */
    public int providerCount(Line line) {
        return sources.getOrDefault(line, List.of()).size();
    }

    /**
     * An open driver registration. Keep the handle for as long as the supplier should participate in
     * reads.
     */
    public final class Provider implements AutoCloseable {
        private final Line line;
        private final DoubleSupplier signal;

        private final Source source;

        private Provider(Line line, Source source, DoubleSupplier signal) {
            this.source = source;
            this.line = line;
            this.signal = Objects.requireNonNull(signal);
        }

        /** Disconnects this driver; closing it again has no effect. */
        @Override
        public void close() {
            var drivers = sources.get(line);
            if (drivers != null && drivers.remove(this) && drivers.isEmpty()) sources.remove(line);
        }
    }

    /**
     * Connects an anonymous signal supplier without sampling it.
     *
     * @param line contact to drive
     * @param signal supplier read when the contact is sampled
     * @return handle for disconnecting this supplier
     */
    public Provider provide(Line line, DoubleSupplier signal) {
        return provide(line, null, signal);
    }

    /**
     * Connects a supplier, optionally naming its diagnostic source.
     *
     * @param line contact to drive
     * @param owner diagnostic source, or null for an anonymous registration
     * @param signal supplier read when the contact is sampled
     * @return handle for disconnecting this supplier
     */
    public Provider provide(Line line, Source owner, DoubleSupplier signal) {
        var driver = new Provider(line, owner, signal);
        sources.computeIfAbsent(line, ignored -> new ArrayList<>()).add(driver);
        return driver;
    }

    /**
     * Samples the drivers and counts strictly positive readings. Unlike providerCount, this does not
     * count connected zero-level drivers.
     *
     * @param line contact to sample
     * @return number of suppliers returning a value greater than zero
     */
    public int count(Line line) {
        var drivers = sources.get(line);
        if (drivers == null) return 0;
        int active = 0;
        for (var driver : drivers) if (driver.signal.getAsDouble() > 0) active++;
        return active;
    }

    /**
     * Tests whether a provider is connected without sampling its level.
     *
     * @param line contact to inspect
     * @return true if the contact currently has at least one driver
     */
    public boolean driven(Line line) {
        return sources.containsKey(line);
    }

    private Provider sensor;
    private java.util.function.BooleanSupplier speedRequired = () -> false;

    /** Supplies the local acquisition result and whether losing it forbids fallback to train speed. */
    public void provideSpeed(java.util.function.DoubleSupplier value,
            java.util.function.BooleanSupplier required) {
        sensor = provide(SPEED, value);
        speedRequired = required;
    }

    double provedSpeed(double fallback) {
        double measured = read(SPEED);
        if (Double.isFinite(measured)) return measured;
        return speedRequired.getAsBoolean() || providerCount(SPEED) > (sensor == null ? 0 : 1)
                ? Double.NaN : fallback;
    }


    /**
     * Samples every driver, ignores non-finite readings, and applies the contact's minimum or maximum
     * rule. The idle value is a fallback, not another sample.
     *
     * @param line contact to read
     * @return combined finite sample, or the contact's idle value if none is available
     */
    public double read(Line line) {
        var drivers = sources.get(line);
        if (drivers == null) return line.idle();
        double value = Double.NaN;
        for (var driver : drivers) {
            double sample = driver.signal.getAsDouble();
            if (!Double.isFinite(sample)) {
                if (line.equals(SPEED) && (driver != sensor || speedRequired.getAsBoolean()))
                    return Double.NaN;
                continue;
            }
            // A signed speed is not a wired OR. Disagreement cannot prove a stop.
            if (line.equals(SPEED) && Double.isFinite(value) && sample != value) return Double.NaN;
            value =
                    Double.isNaN(value)
                            ? sample
                            : line.minimum() ? Math.min(value, sample) : Math.max(value, sample);
        }
        return Double.isNaN(value) ? line.idle() : value;
    }
}

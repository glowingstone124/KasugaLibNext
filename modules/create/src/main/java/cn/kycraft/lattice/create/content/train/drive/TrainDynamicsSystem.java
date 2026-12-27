package cn.kycraft.lattice.create.content.train.drive;

import cn.kycraft.lattice.create.compat.createconsist.TrainAssemblyChanged;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystemType;

import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.function.ToDoubleFunction;

/** Live equipment snapshots supplied by the rolling stock. Re-enumerate equipment on load. */
public final class TrainDynamicsSystem extends TrainDeviceSystem {
    // Fixed gravity for this system's own speed integration, not a mod compatibility setting.
    private static final double GRAVITY_MPS2 = 9.81;
    /**
     * Registration descriptor for the train-level speed integrator, identified by {@code
     * lattice:train_dynamics}.
     */
    public static final TrainDeviceSystemType<TrainDynamicsSystem> TYPE =
            TrainDeviceSystemType.of(
                    ResourceLocation.fromNamespaceAndPath("lattice", "train_dynamics"),
                    TrainDynamicsSystem::new);

    /**
     * Maximum force ratings of one axle before applying the signed traction and brake demands.
     *
     * @param tractionNewtons available traction force in newtons, finite and nonnegative
     * @param brakeNewtons available braking force in newtons, finite and nonnegative
     */
    public record Axle(double tractionNewtons, double brakeNewtons) {
        /**
         * Constructs an axle rating without changing the supplied force values.
         *
         * @param tractionNewtons available traction force in newtons
         * @param brakeNewtons available braking force in newtons
         * @throws IllegalArgumentException if a force rating is negative or non-finite
         */
        public Axle {
            if (!Double.isFinite(tractionNewtons)
                    || !Double.isFinite(brakeNewtons)
                    || tractionNewtons < 0
                    || brakeNewtons < 0) {
                throw new IllegalArgumentException("Invalid axle force rating");
            }
        }
    }

    /**
     * Snapshot for the native speed integrator. Grade is rise / horizontal run in permille,
     * positive uphill along the same positive consist axis as speed and externalForceN. It is
     * upstream motion-state input; this system does not inspect track geometry. externalForceN
     * contains other signed forces only: grade force is generated separately. Reversing motion or
     * the reverser does not reverse gravity on this declared axis.
     *
     * @param massKg positive carriage mass in kilograms
     * @param axles axle ratings copied into an unmodifiable list
     * @param externalForceN signed force in newtons from sources other than grade
     * @param rollingResistanceN nonnegative rolling resistance in newtons
     * @param uphillGradePermille rise per thousand units of horizontal run, positive uphill along the
     * consist axis
     */
    public record CarEquipment(
            double massKg,
            List<Axle> axles,
            double externalForceN,
            double rollingResistanceN,
            double uphillGradePermille) {
        /**
         * Legacy reports retain their external force unchanged and assume zero additional grade.
         *
         * @param massKg positive carriage mass in kilograms
         * @param axles axle ratings to copy
         * @param externalForceN signed non-grade force in newtons
         * @param rollingResistanceN nonnegative rolling resistance in newtons
         */
        public CarEquipment(
                double massKg, List<Axle> axles, double externalForceN, double rollingResistanceN) {
            this(massKg, axles, externalForceN, rollingResistanceN, 0);
        }

        /**
         * Validates the physical inputs and snapshots the axle list. Later changes to the caller's list do
         * not change this report.
         *
         * @param massKg positive carriage mass in kilograms
         * @param axles axle ratings to copy
         * @param externalForceN signed non-grade force in newtons
         * @param rollingResistanceN nonnegative rolling resistance in newtons
         * @param uphillGradePermille rise per thousand units of horizontal run on the positive consist
         * axis
         * @throws IllegalArgumentException if a numeric value is non-finite, the mass is not positive, or
         * the rolling resistance is negative
         * @throws NullPointerException if the axle list or any of its entries is null
         */
        public CarEquipment {
            if (!Double.isFinite(massKg)
                    || massKg <= 0
                    || !Double.isFinite(externalForceN)
                    || !Double.isFinite(rollingResistanceN)
                    || rollingResistanceN < 0
                    || !Double.isFinite(uphillGradePermille)) {
                throw new IllegalArgumentException("Invalid carriage dynamics");
            }
            axles = List.copyOf(axles);
        }

        /**
         * Fixed native gravity: -m*g*sin(theta), with tan(theta) = grade / 1000. A positive uphill
         * grade therefore contributes negative force, in newtons.
         *
         * @return signed grade force in newtons along the positive consist axis
         */
        public double gradeForceN() {
            return -massKg * gradeDecelerationMps2(uphillGradePermille);
        }
    }

    /**
     * The fixed native model, also available to display consumers; no configurable gravity.
     *
     * @param uphillGradePermille finite signed rise per thousand units of horizontal run
     * @return signed gravitational deceleration in metres per second squared, positive on an uphill
     * grade
     * @throws IllegalArgumentException if the grade is non-finite
     */
    public static double gradeDecelerationMps2(double uphillGradePermille) {
        if (!Double.isFinite(uphillGradePermille)) throw new IllegalArgumentException("grade");
        double ratio = uphillGradePermille / 1000;
        return GRAVITY_MPS2 * (ratio / Math.hypot(1, ratio));
    }

    /**
     * Declared starter game vehicle per carriage, not a measurement or a guess from track/world
     * data. Rolling-stock integrations should report real equipment; those reports always take
     * precedence. This starter model is used only by the explicitly selected Lattice drive mode.
     */
    public CarEquipment basicVehicle =
            new CarEquipment(40_000, List.of(new Axle(80_000, 120_000)), 0, 400, 0);

    /** Identifies which source of equipment contributed to the last integration result. */
    public enum EquipmentSource {
        /** No result was produced for the latest evaluated tick, or no step has run. */
        UNAVAILABLE,
        /** Every contributing carriage used a reported equipment snapshot. */
        REPORTED,
        /** Every contributing carriage used the configured starter vehicle. */
        BASIC,
        /** Both reported snapshots and the starter vehicle contributed. */
        MIXED
    }

    private EquipmentSource equipmentSource = EquipmentSource.UNAVAILABLE;

    /**
     * Returns the equipment source selected by the last integration, not a prediction for the next
     * tick.
     *
     * @return last equipment source, initially unavailable
     */
    public EquipmentSource equipmentSource() {
        return equipmentSource;
    }

    private final Map<UUID, CarEquipment> cars = new HashMap<>();
    private long lastStep = Long.MIN_VALUE;
    private List<UUID> lastConsist = List.of();
    private double stepStart;
    private OptionalDouble result = OptionalDouble.empty();

    /**
     * Constructs a train integrator with no equipment reports or cached result.
     *
     * @param manager owning train manager, or null for detached evaluation
     */
    public TrainDynamicsSystem(TrainDeviceManager manager) {
        super(manager);
    }

    /**
     * Replaces one carriage's equipment report. With an attached Create train, the stable ID must
     * identify one of its indexed physical carriages. A detached integrator keeps reports by UUID.
     *
     * @param carriageId physical carriage identity
     * @param equipment new non-null equipment snapshot
     * @throws IllegalArgumentException if the attached train does not contain the supplied carriage ID
     */
    public void report(UUID carriageId, CarEquipment equipment) {
        Objects.requireNonNull(equipment);
        Objects.requireNonNull(carriageId);
        if (manager != null && manager.getTrain() != null) {
            var cds = manager.findCarriage(carriageId);
            if (cds == null) throw new IllegalArgumentException("Unknown carriage " + carriageId);
            cds.reportDynamics(equipment);
        } else cars.put(carriageId, equipment);
    }

    /**
     * Updates the detached report map: an unreliable observation clears it; a reliable mapping retains
     * only IDs in its new consist. Attached reports belong to the carriage manager.
     *
     * @param reliable whether the consist identities are reliable
     * @param mapping observed change, or null if there is no previous mapping
     */
    @Override
    public void onConsistObserved(boolean reliable, TrainAssemblyChanged mapping) {
        if (!reliable) cars.clear();
        else if (mapping != null) cars.keySet().retainAll(mapping.after());
    }

    /**
     * One block = one metre. At 20 ticks/s, acceleration in m/s² changes blocks/tick by a/400.
     * <p>Requires reported equipment for every carriage. All step overloads share the result of the
     * most recent tick, including an empty result, and do not integrate again for the same tick.
     *
     * @param tick control tick used for the shared step cache
     * @param consist physical carriage IDs, with no duplicates
     * @param command command to apply to all carriages
     * @param speed signed starting speed in blocks per tick
     * @return next signed speed in blocks per tick, or empty if integration cannot proceed
     */
    public OptionalDouble step(long tick, List<UUID> consist, CabCommand command, double speed) {
        return step(
                tick, consist, id -> command.signedTraction(), id -> command.brake(), speed, false);
    }

    /**
     * Uses the supplied command for every carriage. The configured starter vehicle is used where no
     * equipment has been reported.
     *
     * @param tick control tick used for the shared step cache
     * @param consist physical carriage IDs, with no duplicates
     * @param command shared traction and braking command
     * @param speed signed starting speed in blocks per tick
     * @return next signed speed in blocks per tick, or empty if integration cannot proceed
     */
    public OptionalDouble stepWithBasicVehicle(
            long tick, List<UUID> consist, CabCommand command, double speed) {
        return step(
                tick, consist, id -> command.signedTraction(), id -> command.brake(), speed, true);
    }

    /**
     * Uses shared traction and looks up each carriage's own brake demand, clamped to the unit
     * interval. Missing reports may use the starter vehicle.
     *
     * @param tick control tick used for the shared step cache
     * @param consist physical carriage IDs, with no duplicates
     * @param command command supplying signed traction
     * @param carriageBrake function returning the brake demand for a physical carriage ID
     * @param speed signed starting speed in blocks per tick
     * @return next signed speed in blocks per tick, or empty if integration cannot proceed
     */
    public OptionalDouble stepWithBasicVehicle(
            long tick,
            List<UUID> consist,
            CabCommand command,
            ToDoubleFunction<UUID> carriageBrake,
            double speed) {
        return step(
                tick,
                consist,
                id -> command.signedTraction(),
                Objects.requireNonNull(carriageBrake),
                speed,
                true);
    }

    /**
     * Consume the outputs of the individual CDSs exactly once per integration step.
     * <p>Only a controlled Lattice-mode local output supplies traction. Brake demand is read per
     * carriage, not copied from the train-wide actuator summary. Missing reports may use the starter
     * vehicle.
     *
     * @param tick control tick used for the shared step cache
     * @param consist physical carriage IDs, with no duplicates
     * @param circuit circuit providing the local output and brake demand by carriage ID
     * @param speed signed starting speed in blocks per tick
     * @return next signed speed in blocks per tick, or empty if integration cannot proceed
     */
    public OptionalDouble stepCarriages(
            long tick,
            List<UUID> consist,
            cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem circuit,
            double speed) {
        return step(
                tick,
                consist,
                id -> {
                    var output = circuit.output(id);
                    return output.controlled()
                                    && output.mode()
                                            == cn.kycraft.lattice.create.content.train.circuit
                                                    .TrainCircuitSystem.TractionMode.LATTICE
                            ? output.command().signedTraction()
                            : 0d;
                },
                circuit::carriageBrake,
                speed,
                true);
    }

    private OptionalDouble step(
            long tick,
            List<UUID> consist,
            ToDoubleFunction<UUID> carriageTraction,
            ToDoubleFunction<UUID> carriageBrake,
            double speed,
            boolean allowBasic) {
        if (lastStep == tick) {
            if (lastConsist.equals(consist)) return result;
            // Re-evaluate changed equipment and commands against the same initial motion.
            // A second caller may already have applied our preceding tentative result.
            if (result.isPresent() && speed == result.getAsDouble()) speed = stepStart;
        }
        stepStart = speed;
        lastConsist = new java.util.ArrayList<>(consist);
        lastStep = tick;
        result = OptionalDouble.empty();
        equipmentSource = EquipmentSource.UNAVAILABLE;
        boolean usedBasic = false, usedReported = false;
        if (!Double.isFinite(speed) || new HashSet<>(consist).size() != consist.size())
            return result;
        double mass = 0, drive = 0, resistance = 0;
        for (UUID id : consist) {
            var cds = manager == null ? null : manager.findCarriage(id);
            CarEquipment car = cds == null ? cars.get(id) : cds.equipment();
            if (car == null && allowBasic) {
                car = basicVehicle;
                usedBasic = true;
            } else if (car != null) usedReported = true;
            if (car == null) return result;
            double traction = carriageTraction.applyAsDouble(id);
            double carBrake = Math.clamp(carriageBrake.applyAsDouble(id), 0d, 1d);
            mass += car.massKg();
            // Sum each car's gravity force before dividing by total mass. Different grades
            // are thereby mass-weighted, while other external forces are added exactly once.
            drive += car.gradeForceN() + car.externalForceN();
            resistance += car.rollingResistanceN();
            for (Axle axle : car.axles()) {
                drive += traction * axle.tractionNewtons();
                resistance += carBrake * axle.brakeNewtons();
            }
        }
        if (mass > 0) {
            equipmentSource =
                    usedBasic
                            ? (usedReported ? EquipmentSource.MIXED : EquipmentSource.BASIC)
                            : EquipmentSource.REPORTED;
            double freeSpeed = speed + drive / (mass * 400);
            double magnitude = Math.max(0, Math.abs(freeSpeed) - resistance / (mass * 400));
            result = OptionalDouble.of(Math.copySign(magnitude, freeSpeed));
        }
        return result;
    }
}

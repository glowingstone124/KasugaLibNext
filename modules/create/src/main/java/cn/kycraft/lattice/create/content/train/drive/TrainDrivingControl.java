package cn.kycraft.lattice.create.content.train.drive;

import cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem;

import java.util.*;

/**
 * Legacy handle submission facade over the same constrained circuit; no independent execution
 * route.
 */
public final class TrainDrivingControl {
    private final TrainCircuitSystem circuit;
    private final cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location;
    private final Map<UUID, TrainDrivingControl> scoped = new HashMap<>();
    private final Map<UUID, TrainCircuitSystem.CabConnection> cabs = new HashMap<>();
    private long sampledTick = Long.MIN_VALUE;
    private Optional<CabCommand> sampled = Optional.empty();

    /**
     * Creates an unscoped handle with a new circuit that is not attached to a train manager.
     */
    public TrainDrivingControl() {
        this(new TrainCircuitSystem(null));
    }

    /**
     * Creates an unscoped handle over the supplied circuit. This handle keeps its own cab
     * connections and command sample.
     *
     * @param circuit circuit through which this handle submits and resolves requests
     * @throws NullPointerException if the circuit is null
     */
    public TrainDrivingControl(TrainCircuitSystem circuit) {
        this(circuit, null);
    }

    private TrainDrivingControl(
            TrainCircuitSystem circuit,
            cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location) {
        this.circuit = Objects.requireNonNull(circuit);
        this.location = location;
    }

    /**
     * Returns a handle for a device location. A train-owned circuit with an attached train looks
     * up the indexed carriage, validates the train ID and carriage index, and uses the carriage's
     * driving-control handle. Other circuits use this handle's own cache. Each cache retains one
     * scoped handle per carriage ID and reuses it while the train ID, index and local block
     * position match.
     *
     * @param location carriage address and local block position for the scoped handle
     * @return the handle for the matching route and position
     * @throws IllegalArgumentException if an attached train cannot resolve the carriage ID or
     *         the address no longer matches that carriage
     * @throws NullPointerException if the location is null
     */
    public synchronized TrainDrivingControl at(
            cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation location) {
        var owner = circuit.getManager();
        if (owner != null && owner.getTrain() != null)
            return owner.carriage(location).drivingControl().at(location);
        var existing = scoped.get(location.carriageId());
        if (existing == null || !existing.location.sameRouting(location)) {
            existing = new TrainDrivingControl(circuit, location);
            scoped.put(location.carriageId(), existing);
        }
        return existing;
    }

    /**
     * Returns this handle's backing circuit. A handle obtained through an attached train's
     * {@code at(location)} lookup is backed by the addressed carriage's local circuit.
     *
     * @return the circuit on which this handle registers cabs and samples commands
     */
    public TrainCircuitSystem circuit() {
        return circuit;
    }

    /**
     * Submits the reverser, traction, independent brake and train brake requests for a cab, with
     * the cab emergency request clear. This handle registers a connection on first submission for
     * the cab ID, using its scoped location or the circuit's single context. Selection is a
     * separate operation.
     *
     * @param cab cab ID under which this handle keeps the connection
     * @param command handle settings to submit for circuit resolution
     * @throws NullPointerException if the cab ID or command is null
     * @throws IllegalArgumentException if scoped registration rejects the route or the ID belongs
     *         to a different device role in that context
     * @throws IllegalStateException if unscoped registration requires an explicit carriage location
     */
    public synchronized void submit(UUID cab, CabCommand command) {
        cabs.computeIfAbsent(
                        cab,
                        id ->
                                location == null
                                        ? circuit.registerCab(id, "Cab " + id)
                                        : circuit.registerCab(location, id, "Cab " + id))
                .submit(
                        new TrainCircuitSystem.CabInput(
                                command.reverser(),
                                command.traction(),
                                command.brakeI(),
                                command.brakeD(),
                                false));
    }

    /**
     * Selects a connected cab in this handle's carriage context, or in the circuit's single
     * context for an unscoped handle.
     *
     * @param cab ID of the registered cab to select
     * @throws IllegalArgumentException if the scoped route is stale or the context has no
     *         connected cab with this ID
     * @throws IllegalStateException if an unscoped selection requires an explicit carriage
     *         location
     */
    public synchronized void select(UUID cab) {
        if (location == null) circuit.selectCab(cab);
        else circuit.selectCab(location, cab);
    }

    /**
     * Clears the cab selection in this handle's scoped or single circuit context. The cab
     * connections and the context's traction mode are retained.
     *
     * @throws IllegalArgumentException if the scoped route is stale
     * @throws IllegalStateException if an unscoped release requires an explicit carriage location
     */
    public synchronized void release() {
        if (location == null) circuit.releaseCab();
        else circuit.releaseCab(location);
    }

    /**
     * Removes this handle's cached connection for the cab and closes it. If the handle has no
     * connection for the ID, it leaves the circuit unchanged. Closing a superseded connection
     * leaves the current registration in place.
     *
     * @param cab ID of the connection to remove from this handle
     */
    public synchronized void remove(UUID cab) {
        var connection = cabs.remove(cab);
        if (connection != null) connection.close();
    }

    /**
     * Samples the backing circuit's resolved command. An attached carriage circuit resolves
     * its train and returns the carriage's local result; the train circuit returns its combined
     * result. This handle reuses its last sample, even an empty one, while the tick key is
     * unchanged. Any different key resamples. The initial sample is empty and has key
     * {@link Long#MIN_VALUE}.
     *
     * @param tick key identifying the sample for this handle
     * @return the resolved command for a controlled circuit when its mode is Lattice, traction
     *         is blocked, or braking is applied; otherwise an empty optional
     */
    public synchronized Optional<CabCommand> command(long tick) {
        if (sampledTick != tick) {
            sampledTick = tick;
            var resolved = circuit.resolve();
            sampled =
                    resolved.controlled()
                                    && (resolved.mode() == TrainCircuitSystem.TractionMode.LATTICE
                                            || resolved.tractionBlocked()
                                            || resolved.command().brake() > 0)
                            ? Optional.of(resolved.command())
                            : Optional.empty();
        }
        return sampled;
    }
}

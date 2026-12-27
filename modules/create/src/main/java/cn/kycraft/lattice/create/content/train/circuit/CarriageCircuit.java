package cn.kycraft.lattice.create.content.train.circuit;

import static cn.kycraft.lattice.create.content.train.circuit.CircuitLines.*;
import static cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.*;

import cn.kycraft.lattice.create.content.train.device.*;
import cn.kycraft.lattice.create.content.train.drive.CabCommand;

import com.mojang.logging.LogUtils;

import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;

import org.slf4j.Logger;

import java.util.*;

/** Owns one carriage's device contacts, emergency latches, local resolution and saved state.
 * A train-wide view may supply a handle, but never transfers another car's device ownership.
 */
final class CarriageCircuit {
    private static final Logger LOGGER = LogUtils.getLogger();
    CarriageDeviceManager carriage;
    long epoch;
    TrainDeviceLocation location;

    private static final class Device {
        final UUID id;
        final String label;
        final Role role;
        CabInput input = CabInput.idle();
        boolean hasCabInput;
        MonitorOutput output = MonitorOutput.clear();
        boolean latched;
        boolean automatic;
        boolean connected = true;

        void acceptCabInput(CabInput value) {
            input = Objects.requireNonNull(value);
            hasCabInput = true;
        }

        Device(UUID id, String label, Role role) {
            this.id = id;
            this.label = label;
            this.role = role;
        }
    }

    private final Map<UUID, Device> devices = new LinkedHashMap<>();
    final Map<UUID, TrainCircuitSystem.CabConnection> cabOwners = new HashMap<>();
    final Map<UUID, TrainCircuitSystem.MonitorConnection> monitorOwners =
            new HashMap<>();
    final Map<UUID, CabPlacement> placements = new HashMap<>();
    private final Set<UUID> bypassed = new HashSet<>();
    private boolean engaged;
    private ResourceLocation profileId = TrainCircuitProfiles.BASIC;
    private boolean profileEmergency;
    boolean controlConflict, following, profileFailed, executionFailed;
    boolean tractionResetRequired;
    private MonitorOutput profileOutput = MonitorOutput.clear();
    private UUID selected;
    private TractionMode mode = TractionMode.LATTICE;
    Resolution resolution =
            new Resolution(
                    false,
                    mode,
                    new CabCommand(CabCommand.Reverser.NEUTRAL, 0d, 0d, 0d),
                    false,
                    false,
                    List.of());

    Optional<CabPlacement> selectedPlacement() {
        return hasActiveSelectedCab() ? Optional.ofNullable(placements.get(selected)) : Optional.empty();
    }

    List<CabPlacement> installedCabs() {
        return devices.values().stream()
                .filter(d -> d.connected && d.role == Role.CAB)
                .map(d -> placements.get(d.id))
                .filter(Objects::nonNull)
                .filter(p -> p.location().carriageId().equals(location.carriageId()))
                .toList();
    }

    TrainControlGroup.LocalCab handle() {
        return new TrainControlGroup.LocalCab(location.carriageId(), devices.get(selected).input,
                masterAtZero(), lines.driven(DISTRIBUTOR));
    }

    void apply(TrainControlGroup command) {
        var id = location.carriageId();
        controlConflict = command.conflict();
        following = command.master() != null && !command.master().equals(id);
        resolve(command.atZero(), command.forCar(id, acceptsControl(carriage)), controlConflict);
    }

    void inhibitGroupTraction() {
        if (!resolution.controlled()) return;
        tractionResetRequired = true;
        var cmd = resolution.command();
        resolution = new Resolution(true, mode, new CabCommand(cmd.reverser(), 0, cmd.brakeI(), cmd.brakeD()),
                resolution.emergency(), true, resolution.activeMonitors());
    }

    boolean hasActiveSelectedCab() {
        Device cab = devices.get(selected);
        return cab != null
                && cab.role == Role.CAB
                && cab.connected
                && !bypassed.contains(cab.id);
    }

    boolean masterAtZero() {
        // An idle default on registration or reload is not a handle observation.
        // Neither a neutral reverser nor a suppressed output proves zero traction demand.
        Device cab = devices.get(selected);
        return hasActiveSelectedCab() && cab.hasCabInput && cab.input.traction() == 0;
    }

    void relocate(TrainDeviceLocation next) {
        net.minecraft.core.BlockPos pos =
                location != null && net.minecraft.core.BlockPos.ZERO.equals(next.position())
                        ? location.position()
                        : next.position();
        location =
                new TrainDeviceLocation(
                        next.trainId(), next.carriageIndex(), next.carriageId(), pos);
        if (!placements.isEmpty()) {
            for (var entry : List.copyOf(placements.entrySet())) {
                CabPlacement p = entry.getValue();
                TrainDeviceLocation updated =
                        new TrainDeviceLocation(
                                next.trainId(),
                                next.carriageIndex(),
                                next.carriageId(),
                                p.location().position());
                if (!p.location().sameRouting(updated)) {
                    placements.put(
                            entry.getKey(), new CabPlacement(p.id(), updated, p.facing()));
                }
            }
        }
    }

    void retireLiveOwnership() {
        epoch++;
        cabOwners.clear();
        monitorOwners.clear();
        placements.clear();
        for (Device d : devices.values()) {
            if (d.role == Role.CAB) {
                d.latched |= d.input.emergency();
                d.input = CabInput.idle();
                d.hasCabInput = false;
                d.connected = false;
            } else if (d.role == Role.MONITOR) {
                d.latched |= d.output.emergency();
                d.connected = false;
            }
        }
    }

    private Device register(UUID id, String label, Role role) {
        Objects.requireNonNull(id);
        Objects.requireNonNull(label);
        Device old = devices.get(id);
        if (old != null && old.role != role)
            throw new IllegalArgumentException("Device role changed");
        if (old != null && old.connected) return old;
        Device d = new Device(id, label, role);
        d.latched = old != null && old.latched;
        if (old != null) {
            d.output = old.output;
            d.automatic = old.automatic;
        }
        devices.put(id, d);
        return d;
    }

    public CabConnection registerCab(UUID id, String label) {
        return new CabConnection(register(id, label, Role.CAB));
    }

    public MonitorConnection registerMonitor(UUID id, String label) {
        return new MonitorConnection(register(id, label, Role.MONITOR));
    }

    public final class CabConnection implements AutoCloseable {
        private final Device device;

        private CabConnection(Device d) {
            device = d;
        }

        public void submit(CabInput input) {
            if (device.connected && devices.get(device.id) == device)
                device.acceptCabInput(input);
        }

        @Override
        public void close() {
            remove(device);
        }
    }

    public final class MonitorConnection implements AutoCloseable {
        private final Device device;

        private MonitorConnection(Device d) {
            device = d;
        }

        public void drive(MonitorOutput output) {
            if (device.connected && devices.get(device.id) == device)
                device.output = Objects.requireNonNull(output);
        }

        @Override
        public void close() {
            remove(device);
        }
    }

    private void remove(Device d) {
        if (devices.get(d.id) != d || !d.connected) return;
        d.connected = false;
        if (d.role == Role.MONITOR
                && (d.latched
                        || d.output.emergency()
                        || d.output.minimumBrake() > 0
                        || d.output.tractionBlocked())) {
            // Losing an active protection source is a fault, not permission to release the
            // brakes.
            d.latched = true;
            d.automatic = false;
            d.output = new MonitorOutput(true, d.output.minimumBrake(), true);
        } else if (d.role == Role.CAB && (d.latched || d.input.emergency())) {
            d.latched = true;
            d.input = CabInput.idle();
        } else devices.remove(d.id, d);
        if (Objects.equals(selected, d.id)) selected = null;
    }

    public void selectCab(UUID id) {
        Device d = devices.get(id);
        if (d == null || d.role != Role.CAB || !d.connected)
            throw new IllegalArgumentException("Unknown cab");
        selected = id;
        engaged = true;
    }

    public void releaseCab() {
        selected = null;
    }

    public void setBypassed(UUID id, boolean value) {
        if (!devices.containsKey(id)) throw new IllegalArgumentException("Unknown device");
        if (value) bypassed.add(id);
        else bypassed.remove(id);
    }

    public void setTractionMode(TractionMode value) {
        mode = Objects.requireNonNull(value);
        engaged = true;
    }

    public void selectProfile(ResourceLocation id) {
        TrainCircuitProfiles.get(id);
        profileId = id;
    }

    public ResourceLocation profileId() {
        return profileId;
    }

    public TractionMode tractionMode() {
        return mode;
    }

    /** A source must withdraw its emergency level before its latch can be reset. */
    private double speed = Double.NaN;

    /** Existing explicit speed observation, in blocks/tick. No sensor access. */
    public void observeSpeed(double speed) {
        this.speed = speed;
    }

    private double provedSpeed() {
        return lines.provedSpeed(speed);
    }

    public void resetEmergency() {
        double speed = provedSpeed();
        if (!Double.isFinite(speed) || Math.abs(speed) > 1e-6) return;
        Device cab = devices.get(selected);
        if (cab != null && cab.input.traction() != 0) return;
        for (Device d : devices.values()) {
            if (!d.connected) {
                d.latched = false;
                d.automatic = false;
                d.output = MonitorOutput.clear();
                d.input = CabInput.idle();
            } else if (!(d.role == Role.CAB ? d.input.emergency() : d.output.emergency())) {
                d.latched = false;
                d.automatic = false;
            }
        }
        if (!profileOutput.emergency()) profileEmergency = false;
    }

    public List<DeviceStatus> devices() {
        return devices.values().stream()
                .map(
                        d ->
                                new DeviceStatus(
                                        d.id,
                                        d.label,
                                        d.role,
                                        bypassed.contains(d.id),
                                        Objects.equals(selected, d.id),
                                        d.connected))
                .toList();
    }

    final CircuitLines lines = new CircuitLines();
    double localBrake;

    CarriageCircuit() {
        lines.provide(MASTER, () -> hasActiveSelectedCab() ? 1 : 0);
        lines.provide(TRACTION, () -> resolution.command().traction());
        lines.provide(
                REVERSER,
                () ->
                        switch (resolution.command().reverser()) {
                            case FORWARD -> 1;
                            case REVERSE -> -1;
                            default -> 0;
                        });
        lines.provide(TRAIN_BRAKE, () -> localBrake);
        lines.provide(INDEPENDENT_BRAKE, () -> resolution.command().brakeI());
        lines.provide(EMERGENCY, () -> resolution.emergency() ? 1 : 0);
    }

    public Resolution resolution() {
        if (executionFailed || profileFailed || !lines.driven(APPLIED_BRAKE)) return resolution;
        try {
            double force = Math.clamp(lines.read(APPLIED_BRAKE), 0, 1);
            return withBrake(resolution, force, force > 0);
        } catch (RuntimeException failure) {
            LOGGER.error("Brake feedback failed on {}", location, failure);
            failControl();
            return resolution;
        }
    }

    // No callbacks or external line reads here. An extension can fail before a group
    // has been formed, or after only some cars have been resolved.
    void failControl() {
        executionFailed = true;
        boolean emergency = profileEmergency || resolution.emergency();
        double brake = Math.max(resolution.command().brakeD(), profileOutput.minimumBrake());
        var cab = devices.get(selected);
        if (hasActiveSelectedCab()) brake = Math.max(brake, cab.input.brakeD());
        for (var device : devices.values()) {
            if (bypassed.contains(device.id)) continue;
            if (device.role == Role.MONITOR) brake = Math.max(brake, device.output.minimumBrake());
            if (device.role == Role.CAB ? device.input.emergency() : device.output.emergency()) {
                device.latched = true;
                device.automatic = false;
            }
            emergency |= device.latched;
        }
        if (!engaged && !hasActiveSelectedCab() && !resolution.controlled()
                && !emergency && brake == 0) return;
        tractionResetRequired = true;
        localBrake = emergency ? 1 : brake;
        resolution = new Resolution(true, mode,
                new CabCommand(CabCommand.Reverser.NEUTRAL, 0, resolution.command().brakeI(), localBrake),
                emergency, true, resolution.activeMonitors());
    }

    /** Called once after all input/monitor phases. No world or vehicle reads occur here. */
    private boolean acceptsControl(CarriageDeviceManager car) {
        if (devices.values().stream().anyMatch(d -> d.connected && d.role == Role.CAB))
            return true;
        var equipment = car.equipment();
        return equipment != null
                && equipment.axles().stream().anyMatch(a -> a.tractionNewtons() > 0);
    }

    Resolution resolve(boolean masterAtZero) {
        return resolve(masterAtZero, null, false);
    }

    private Resolution resolve(boolean masterAtZero, CabInput remote, boolean conflict) {
        double speed = provedSpeed();
        Device cab = devices.get(selected);
        boolean selectedCab = cab != null && cab.connected && !bypassed.contains(cab.id);
        CabInput input = remote != null ? remote : selectedCab ? cab.input : CabInput.idle();
        double brake = input.brakeD();
        // A trailing valve may exhaust for its own protection, never for a copied handle.
        localBrake = selectedCab && !conflict ? input.brakeD() : 0;
        boolean emergency = false, blocked = conflict;
        List<UUID> active = new ArrayList<>();
        List<MonitorOutput> monitorInputs = new ArrayList<>();
        for (Device d : devices.values()) {
            boolean level = d.role == Role.CAB ? d.input.emergency() : d.output.emergency();
            if (level) {
                // An automatic trip must never downgrade an existing manual or fault latch.
                d.automatic =
                        (!d.latched || d.automatic)
                                && d.role == Role.MONITOR
                                && d.output.releaseAtStop();
                d.latched = true;
            } else if (d.automatic
                    && d.connected
                    && Double.isFinite(speed)
                    && Math.abs(speed) <= 1e-6) {
                // The brake releases at standstill even under power. Only an effective
                // automatic trip can require the driver to return the handle to zero.
                if (!bypassed.contains(d.id)) tractionResetRequired = true;
                d.latched = false;
                d.automatic = false;
            }
            if (bypassed.contains(d.id)) continue;
            if (d.role == Role.CAB) {
                emergency |= d.latched;
                continue;
            }
            monitorInputs.add(d.output);
            emergency |= d.latched;
            blocked |= d.output.tractionBlocked();
            localBrake = Math.max(localBrake, d.output.minimumBrake());
            brake = Math.max(brake, d.output.minimumBrake());
            if (d.latched || d.output.tractionBlocked() || d.output.minimumBrake() > 0)
                active.add(d.id);
        }
        try {
            profileOutput = Objects.requireNonNull(TrainCircuitProfiles.get(profileId)
                    .additionalConstraints(input, List.copyOf(monitorInputs)));
            profileFailed = false;
        } catch (RuntimeException failure) {
            if (!profileFailed) LOGGER.error("Protection {} failed on {}", profileId, location, failure);
            profileFailed = true;
            // Keep known brake demands, but never reuse a previous traction request.
            tractionResetRequired = true;
            blocked = true;
        }
        profileEmergency |= profileOutput.emergency();
        emergency |= profileEmergency;
        blocked |= profileOutput.tractionBlocked();
        localBrake = Math.max(localBrake, profileOutput.minimumBrake());
        brake = Math.max(brake, profileOutput.minimumBrake());
        if (emergency) {
            brake = 1;
            blocked = true;
        }
        executionFailed = false;
        if (!emergency && !profileFailed && masterAtZero) tractionResetRequired = false;
        blocked |= tractionResetRequired || brake > 0 || input.brakeI() > 0;
        engaged |= selectedCab || !active.isEmpty() || emergency || blocked || brake > 0;
        boolean controlled = engaged || following && acceptsControl(carriage);
        resolution =
                new Resolution(
                        controlled,
                        mode,
                        new CabCommand(
                                input.reverser(),
                                blocked ? 0 : input.traction(),
                                input.brakeI(),
                                brake),
                        emergency,
                        blocked,
                        List.copyOf(active));
        return resolution;
    }

    void writeData(CompoundTag tag) {
        tag.putString("TractionMode", mode.name());
        tag.putBoolean("Engaged", engaged);
        tag.putString("Profile", profileId.toString());
        tag.putBoolean("ProfileEmergency", profileEmergency);
        tag.putBoolean("TractionResetRequired", tractionResetRequired);
        if (selected != null) tag.putUUID("SelectedCab", selected);
        ListTag settings = new ListTag();
        Set<UUID> ids = new LinkedHashSet<>(devices.keySet());
        bypassed.stream().filter(id -> !devices.containsKey(id)).sorted().forEach(ids::add);
        for (UUID id : ids) {
            Device d = devices.get(id);
            CompoundTag t = new CompoundTag();
            t.putUUID("Id", id);
            t.putBoolean("Bypassed", bypassed.contains(id));
            t.putBoolean("Emergency", d != null && d.latched);
            if (d != null) {
                t.putString("Label", d.label);
                t.putString("Role", d.role.name());
                t.putBoolean("TractionBlocked", d.output.tractionBlocked());
                t.putDouble("MinimumBrake", d.output.minimumBrake());
                t.putBoolean("RequestedEmergency", d.output.emergency());
                t.putBoolean("AutomaticLatch", d.automatic);
                t.putBoolean("ReleaseAtStop", d.output.releaseAtStop());
            }
            settings.add(t);
        }
        tag.put("Devices", settings);
    }

    void readData(CompoundTag tag, int version) {
        cabOwners.clear();
        monitorOwners.clear();
        placements.clear();
        devices.clear();
        bypassed.clear();
        mode = parseTractionMode(tag);
        engaged = tag.getBoolean("Engaged");
        profileId = parseProfileId(tag);
        profileEmergency = tag.getBoolean("ProfileEmergency");
        tractionResetRequired = tag.getBoolean("TractionResetRequired");
        profileOutput = MonitorOutput.clear();
        selected = tag.hasUUID("SelectedCab") ? tag.getUUID("SelectedCab") : null;
        for (Tag entry : tag.getList("Devices", Tag.TAG_COMPOUND)) {
            CompoundTag t = (CompoundTag) entry;
            if (!t.hasUUID("Id")) continue;
            UUID id = t.getUUID("Id");
            if (t.getBoolean("Bypassed")) bypassed.add(id);
            if (t.contains("Role", Tag.TAG_STRING)) {
                Role role = parseRole(t.getString("Role"), id);
                if (role == null) continue;
                Device d = new Device(id, t.getString("Label"), role);
                d.connected = false;
                d.latched = t.getBoolean("Emergency");
                d.automatic =
                        role == Role.MONITOR && d.latched && t.getBoolean("AutomaticLatch");
                double minBrake = t.getDouble("MinimumBrake");
                if (!Double.isFinite(minBrake)) minBrake = 0d;
                minBrake = Math.clamp(minBrake, 0d, 1d);
                d.output =
                        new MonitorOutput(
                                t.getBoolean("TractionBlocked"),
                                minBrake,
                                t.getBoolean("RequestedEmergency"),
                                role == Role.MONITOR
                                        && t.getBoolean("RequestedEmergency")
                                        && t.getBoolean("ReleaseAtStop"));
                devices.put(id, d);
            }
        }
        resolve(false);
    }

    private static TractionMode parseTractionMode(CompoundTag tag) {
        if (!tag.contains("TractionMode", Tag.TAG_STRING)) return TractionMode.LATTICE;
        String raw = tag.getString("TractionMode");
        if ("KASUGA".equalsIgnoreCase(raw)) return TractionMode.LATTICE;
        try {
            return TractionMode.valueOf(raw);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("未知牵引模式 '{}'，已降级为 LATTICE", raw);
            return TractionMode.LATTICE;
        }
    }

    private static ResourceLocation parseProfileId(CompoundTag tag) {
        if (!tag.contains("Profile", Tag.TAG_STRING)) return TrainCircuitProfiles.BASIC;
        String raw = tag.getString("Profile");
        ResourceLocation parsed = ResourceLocation.tryParse(raw);
        if (parsed != null && "kasuga".equals(parsed.getNamespace())) {
            parsed = ResourceLocation.fromNamespaceAndPath("lattice", parsed.getPath());
        }
        if (parsed != null && TrainCircuitProfiles.ids().contains(parsed)) {
            return parsed;
        }
        LOGGER.warn("未知或非法的列车电路配置 '{}'，已降级为 {}", raw, TrainCircuitProfiles.BASIC);
        return TrainCircuitProfiles.BASIC;
    }

    private static Role parseRole(String raw, UUID id) {
        try {
            return Role.valueOf(raw);
        } catch (IllegalArgumentException e) {
            LOGGER.warn("未知列车电路设备角色 '{}'（设备 {}），已跳过该设备状态恢复", raw, id);
            return null;
        }
    }
}

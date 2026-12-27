package cn.kycraft.lattice.create.content.train.circuit;

import static cn.kycraft.lattice.create.content.train.circuit.TrainCircuitSystem.*;

import cn.kycraft.lattice.create.content.train.drive.CabCommand;

import java.util.*;

/** Immutable handle snapshots. Only a single owner can command a wired group. */
record TrainControlGroup(UUID master, CabInput handle, boolean atZero,
                         boolean pneumatic, boolean conflict) {
    record LocalCab(UUID car, CabInput input, boolean atZero, boolean pneumatic) {}

    static TrainControlGroup arbitrate(List<LocalCab> requests) {
        if (requests.size() != 1)
            return new TrainControlGroup(null, CabInput.idle(), false, false, requests.size() > 1);
        var cab = requests.getFirst();
        return new TrainControlGroup(cab.car(), cab.input(), cab.atZero(), cab.pneumatic(), false);
    }

    CabInput forCar(UUID car, boolean powered) {
        if (master == null) return CabInput.idle();
        if (master.equals(car)) return handle;
        // Train pipe pressure is propagated by the pneumatic model. The independent valve stays local.
        return new CabInput(handle.reverser(), powered ? handle.traction() : 0,
                0, pneumatic ? 0 : handle.brakeD(), false);
    }

    static Resolution combine(List<ArbitratedInput> inputs) {
        var controlled = inputs.stream().filter(i -> i.resolution().controlled()).toList();
        if (controlled.isEmpty()) return uncontrolledResolution();
        if (controlled.size() == 1) return controlled.getFirst().resolution();

        var authorities = controlled.stream().filter(ArbitratedInput::cabAuthority).toList();
        boolean authorityConflict = authorities.size() > 1;
        boolean emergency = false;
        boolean blocked = authorityConflict;
        double brakeD = 0d;
        double maxBrakeI = 0d;
        Set<UUID> activeMonitors = new LinkedHashSet<>();
        for (ArbitratedInput item : controlled) {
            Resolution r = item.resolution();
            emergency |= r.emergency();
            blocked |= r.tractionBlocked();
            brakeD = Math.max(brakeD, r.command().brakeD());
            maxBrakeI = Math.max(maxBrakeI, r.command().brakeI());
            activeMonitors.addAll(r.activeMonitors());
        }
        if (emergency) {
            brakeD = 1d;
            blocked = true;
        }

        TractionMode mode;
        CabCommand.Reverser reverser;
        double brakeI;
        double traction;
        if (authorities.size() == 1) {
            Resolution master = authorities.getFirst().resolution();
            mode = master.mode();
            reverser = master.command().reverser();
            brakeI = master.command().brakeI();
            if (brakeD > 0 || brakeI > 0) blocked = true;
            traction = blocked ? 0d : master.command().traction();
        } else {
            List<ArbitratedInput> modeSources = authorities.isEmpty() ? controlled : authorities;
            TractionMode firstMode = modeSources.getFirst().resolution().mode();
            boolean uniformMode =
                    modeSources.stream().allMatch(i -> i.resolution().mode() == firstMode);
            mode = uniformMode ? firstMode : TractionMode.NATIVE;
            reverser = CabCommand.Reverser.NEUTRAL;
            brakeI = authorities.isEmpty() ? 0d : maxBrakeI;
            if (brakeD > 0 || brakeI > 0) blocked = true;
            traction = 0d;
        }
        return new Resolution(
                true,
                mode,
                new CabCommand(reverser, traction, brakeI, brakeD),
                emergency,
                blocked,
                List.copyOf(activeMonitors));
    }
}

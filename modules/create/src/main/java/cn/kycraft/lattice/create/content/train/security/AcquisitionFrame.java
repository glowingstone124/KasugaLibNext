package cn.kycraft.lattice.create.content.train.security;

import static cn.kycraft.lattice.create.content.train.security.TrainInputEvents.*;

import java.util.*;

/** One ballot per physical input. Never splice an axle pulse or a carrier from another source. */
final class AcquisitionFrame {
    private record Passage(JointPassage value, long tick) {}
    private record Vote(MotionFrame frame, double speed) {}

    private final List<Passage> passages = new ArrayList<>();
    private Model model;
    private boolean modelDirty;
    private Speed speed;
    private TrackCodes codes;
    private JointLevel level;
    private long speedTick = Long.MIN_VALUE, codesTick = Long.MIN_VALUE, levelTick = Long.MIN_VALUE;

    void accept(Object value, long tick) {
        switch (value) {
            case Speed v -> {
                if (tick >= speedTick) {
                    speed = v;
                    speedTick = tick;
                }
            }
            case Model v -> {
                model = v;
                modelDirty = true;
            }
            case TrackCodes v -> {
                if (tick >= codesTick) {
                    codes = v;
                    codesTick = tick;
                }
            }
            case JointLevel v -> {
                if (tick >= levelTick) {
                    level = v;
                    levelTick = tick;
                }
            }
            case JointPassage v -> passages.add(new Passage(v, tick));
            default -> throw new IllegalArgumentException("Unknown acquisition event");
        }
    }

    static UUID elect(Map<UUID, AcquisitionFrame> inputs, UUID current, int minimum, long tick) {
        Map<Vote, List<UUID>> ballots = new HashMap<>();
        for (var entry : inputs.entrySet()) {
            var frame = entry.getValue();
            if (frame.speed == null || frame.speedTick != tick) continue;
            double signed = frame.speed.metersPerSecond();
            var key = new Vote(frame.speed.frame(), signed == 0 ? 0 : signed);
            ballots.computeIfAbsent(key, ignored -> new ArrayList<>()).add(entry.getKey());
        }
        int most = ballots.values().stream().mapToInt(List::size).max().orElse(0);
        if (most < minimum) return null;
        List<UUID> best = null;
        boolean tie = false;
        for (var group : ballots.values()) {
            if (group.size() != most) continue;
            if (group.contains(current)) return current;
            tie |= best != null;
            best = group;
        }
        return tie || best == null ? null : Collections.min(best);
    }

    /** Publish one coherent source. Return signed metres per simulation tick at 20 ticks/s. */
    double publish(CarriageEventBus.Port port, long tick, boolean switched) {
        if (model != null && (switched || modelDirty)) port.emit(MODEL, model, tick);
        modelDirty = false;
        port.emit(SPEED, speed, tick);
        if (codes != null && codesTick == tick) port.emit(TRACK_CODES, codes, tick);
        if (level != null && levelTick == tick) port.emit(JOINT_LEVEL, level, tick);
        for (var passage : passages) port.emit(JOINT, passage.value(), passage.tick());
        return speed.metersPerSecond() / 20;
    }

    void finish() {
        speed = null;
        codes = null;
        level = null;
        speedTick = codesTick = levelTick = Long.MIN_VALUE;
        passages.clear();
    }

    void resetSamples() {
        finish();
        // A model describes this connected provider, independent of a single speed vote.
        modelDirty = model != null;
    }
}

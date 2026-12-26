package cn.kycraft.lattice.create.content.train.security;

import net.minecraft.resources.ResourceLocation;

import java.util.Map;
import java.util.UUID;

/**
 * Typed observations on one carriage's {@link CarriageEventBus}. A selected acquisition
 * provider publishes speed, vehicle model and joint data through its
 * {@link TrainSecuritySystem.DeviceConnection}. Model, validity, joint level and signal-test
 * state can be replayed to new listeners; speed samples and passage pulses are live events.
 * The bus records emitter, occurrence tick and dispatch tick separately from these payloads.
 */
public final class TrainInputEvents {
    private TrainInputEvents() {}

    /**
     * Identifies the acquisition frame in which speed and passage directions are measured.
     * References compare the complete frame value, including both carriage IDs. A single-carriage
     * vehicle can use the same carriage for both ends.
     *
     * @param id identity for this acquisition axis and consist configuration
     * @param forwardCarriageId carriage at the positive end of the frame
     * @param reverseCarriageId carriage at the negative end of the frame
     */
    public record MotionFrame(UUID id, UUID forwardCarriageId, UUID reverseCarriageId) {
        /**
         * Creates a frame with both reference ends identified.
         *
         * @throws NullPointerException if any identifier is null
         * @param id identity for this acquisition axis and consist configuration
         * @param forwardCarriageId carriage at the positive end of the frame
         * @param reverseCarriageId carriage at the negative end of the frame
         */
        public MotionFrame {
            java.util.Objects.requireNonNull(id);
            java.util.Objects.requireNonNull(forwardCarriageId);
            java.util.Objects.requireNonNull(reverseCarriageId);
        }
    }

    /**
     * Freezes the orientation of a physical cab in an acquisition frame. Its direction comes
     * from cab placement; moving the reverser does not change this value.
     *
     * @param cabId identity of the selected cab device
     * @param frame acquisition frame used to interpret subsequent observations
     * @param direction {@code +1} when the cab faces the positive end, {@code -1} for the other end
     */
    public record CabReference(UUID cabId, MotionFrame frame, int direction) {
        /**
         * Creates an oriented reference for a cab in the supplied frame.
         *
         * @throws NullPointerException if the cab ID or frame is null
         * @throws IllegalArgumentException if the direction is neither {@code +1} nor {@code -1}
         * @param cabId identity of the selected cab device
         * @param frame acquisition frame used to interpret subsequent observations
         * @param direction {@code +1} when the cab faces the positive end, {@code -1} for the other end
         */
        public CabReference {
            java.util.Objects.requireNonNull(cabId);
            java.util.Objects.requireNonNull(frame);
            if (direction != 1 && direction != -1) throw new IllegalArgumentException("direction");
        }

        /**
         * Selects which physical carriage is in front of this cab according to its facing.
         *
         * @return the forward end for {@code +1}, otherwise the reverse end
         */
        public UUID leadingCarriageId() {
            return direction == 1 ? frame.forwardCarriageId() : frame.reverseCarriageId();
        }

        /**
         * Expresses a measured speed in this cab's fixed orientation. The sample needs the same
         * frame; its optional cab metadata is not used in the conversion.
         *
         * @param sample signed vehicle-frame speed sample
         * @return metres per second, positive toward this cab's facing direction
         * @throws IllegalArgumentException if the sample belongs to a different or unspecified frame
         * @throws NullPointerException if the sample is null
         */
        public double speed(Speed sample) {
            if (!frame.equals(sample.frame())) throw new IllegalArgumentException("Motion frame changed");
            return sample.metersPerSecond() * direction;
        }

        /**
         * Checks the frame and the reference-end flag selected by this cab. The passage's travel
         * direction does not affect whether its reference is accepted.
         *
         * @param passage joint crossing to test
         * @return whether it names the same frame and includes this cab's reference end
         * @throws NullPointerException if the passage is null
         */
        public boolean accepts(JointPassage passage) {
            return frame.equals(passage.frame())
                    && (direction == 1 ? passage.forwardReference() : passage.reverseReference());
        }

        /**
         * Converts an accepted joint crossing's vehicle-frame direction into this cab's orientation.
         *
         * @param passage crossing at this cab's reference end
         * @return {@code +1} for movement in the cab's facing direction, otherwise {@code -1}
         * @throws IllegalArgumentException if the crossing uses another frame or reference end
         * @throws NullPointerException if the passage is null
         */
        public int passageDirection(JointPassage passage) {
            if (!accepts(passage)) throw new IllegalArgumentException("Wrong axle reference");
            return passage.direction() * direction;
        }
    }

    /**
     * One signed longitudinal speed measurement in the vehicle's fixed orientation.
     * A receiver can use {@link CabReference#speed(Speed)} to express it in a chosen cab frame.
     *
     * @param metersPerSecond finite signed speed in metres per second
     * @param frame acquisition coordinate frame, or null when no frame is supplied
     * @param cab optional selected cab in that same frame
     * @param deviceErrors diagnostic text for individual devices, keyed by device ID;
     *        stored as an unmodifiable snapshot
     */
    public record Speed(double metersPerSecond, MotionFrame frame, CabReference cab, java.util.Map<UUID, String> deviceErrors) {
        /**
         * Creates a scalar sample without frame, cab or device diagnostics.
         *
         * @param metersPerSecond finite signed vehicle speed in metres per second
         * @throws IllegalArgumentException if the speed is not finite
         */
        public Speed(double metersPerSecond) {
            this(metersPerSecond, null, null, java.util.Map.of());
        }

        /**
         * Captures a snapshot of device diagnostics and checks the optional cab against the frame.
         *
         * @throws IllegalArgumentException if speed is not finite or the cab and sample frames differ
         * @throws NullPointerException if the map, a key or a message is null
         * @param metersPerSecond finite signed speed in metres per second
         * @param frame acquisition coordinate frame, or null when no frame is supplied
         * @param cab optional selected cab in that same frame
         * @param deviceErrors diagnostic text for individual devices, keyed by device ID; stored as an
         * unmodifiable snapshot
         */
        public Speed {
            if (!Double.isFinite(metersPerSecond)) throw new IllegalArgumentException("speed");
            deviceErrors = java.util.Map.copyOf(deviceErrors);
            if (cab != null && !cab.frame().equals(frame)) throw new IllegalArgumentException("frame");
        }
    }

    /**
     * Acquisition-provided grade model for route prediction, separate from a speed sample.
     *
     * @param gradeModel policy describing how this vehicle backend accounts for grade
     */
    public record Model(cn.kycraft.lattice.create.content.train.drive.TrainGradeModel gradeModel) {
        /**
         * Creates a vehicle-model observation.
         *
         * @throws NullPointerException if the grade model is null
         * @param gradeModel policy describing how this vehicle backend accounts for grade
         */
        public Model { java.util.Objects.requireNonNull(gradeModel); }
    }
    /** Retained vehicle-model state, replayed per source when a listener subscribes. */
    public static final CarriageEventBus.Type<Model> MODEL = type("vehicle_model", Model.class, true);

    /**
     * Selection and freshness information reported to consumers of carriage inputs.
     *
     * @param selectedSource selected acquisition device ID, or null when no source is selected
     * @param valid whether the selected source has supplied usable input
     * @param reason diagnostic supplied by the publisher; the security system uses the empty
     *        string for a fresh speed sample
     */
    public record SourceValidity(UUID selectedSource, boolean valid, String reason) {}

    /**
     * Latest insulated-joint input level, suitable for initializing a late subscriber.
     *
     * @param high whether the device reports the level as asserted
     */
    public record JointLevel(boolean high) {}

    /**
     * One joint-crossing pulse. The end flags say which references observed this crossing;
     * both can be true, and an unreferenced crossing can have neither.
     *
     * @param eventId producer-supplied identity of the passage
     * @param direction travel direction along the acquisition axis, {@code +1} or {@code -1}
     * @param frame coordinate frame, or null for an unreferenced pulse
     * @param forwardReference whether the forward reference end observed the crossing
     * @param reverseReference whether the reverse reference end observed the crossing
     */
    public record JointPassage(UUID eventId, int direction, MotionFrame frame,
            boolean forwardReference, boolean reverseReference) {
        /**
         * Creates a pulse with no acquisition frame and neither reference-end flag set.
         *
         * @param eventId producer-supplied passage identity
         * @param direction travel direction along the vehicle axis
         * @throws IllegalArgumentException if direction is neither {@code +1} nor {@code -1}
         */
        public JointPassage(UUID eventId, int direction) {
            this(eventId, direction, null, false, false);
        }
        /**
         * Creates a passage with the supplied frame and reference flags.
         *
         * @throws IllegalArgumentException if direction is neither {@code +1} nor {@code -1}
         * @param eventId producer-supplied identity of the passage
         * @param direction travel direction along the acquisition axis, {@code +1} or {@code -1}
         * @param frame coordinate frame, or null for an unreferenced pulse
         * @param forwardReference whether the forward reference end observed the crossing
         * @param reverseReference whether the reverse reference end observed the crossing
         */
        public JointPassage {
            if (direction != 1 && direction != -1) throw new IllegalArgumentException("direction");
        }
    }

    /**
     * Track-code maps at the two physical reference axles; both maps are copied on construction.
     *
     * @param frame motion frame that identifies the reference carriages
     * @param forward codes sampled at the forward reference
     * @param reverse codes sampled at the reverse reference
     */
    public record TrackCodes(MotionFrame frame, Map<String, String> forward, Map<String, String> reverse) {
        /**
         * Retains the non-null motion frame and takes immutable snapshots of both direction maps.
         *
         * @param frame reference frame for this sample
         * @param forward forward reference codes to copy
         * @param reverse reverse reference codes to copy
         */
        public TrackCodes {
            java.util.Objects.requireNonNull(frame);
            forward = Map.copyOf(forward);
            reverse = Map.copyOf(reverse);
        }

        /**
         * Selects codes only when the cab reference uses this sample's frame and its leading carriage
         * matches the requested carriage.
         *
         * @param reference cab reference, or null when none is available
         * @param carriage current carriage identity
         * @return the selected directional map, or an empty map for a mismatch
         */
        public Map<String, String> at(CabReference reference, UUID carriage) {
            if (reference == null || !frame.equals(reference.frame())
                    || !reference.leadingCarriageId().equals(carriage)) return Map.of();
            return reference.direction() == 1 ? forward : reverse;
        }
    }

    /**
     * Non-retained acquisition event for the two directional track-code maps; an earlier tick is not
     * replayed.
     */
    public static final CarriageEventBus.Type<TrackCodes> TRACK_CODES =
            type("track_codes", TrackCodes.class, false);

    /**
     * An explicitly supplied signal-test observation.
     *
     * @param signalId identifier supplied for the signal under test
     * @param red whether the reported indication is red
     * @param valid whether the reported indication is valid
     */
    public record Signal(UUID signalId, boolean red, boolean valid) {}

    /** Live signed speed samples. A newly attached listener receives subsequent samples. */
    public static final CarriageEventBus.Type<Speed> SPEED = type("speed", Speed.class, false);
    /** Retained acquisition validity from the reporting source, including loss of selection. */
    public static final CarriageEventBus.Type<SourceValidity> VALIDITY =
            type("source_validity", SourceValidity.class, true);
    /** Retained insulated-joint level; use {@link #JOINT} for individual crossings. */
    public static final CarriageEventBus.Type<JointLevel> JOINT_LEVEL =
            type("joint_level", JointLevel.class, true);
    /** Live joint-crossing pulses; an old crossing is not replayed to a late subscriber. */
    public static final CarriageEventBus.Type<JointPassage> JOINT =
            type("joint_passage", JointPassage.class, false);
    /** Retained signal-test state for listeners on this carriage. */
    public static final CarriageEventBus.Type<Signal> SIGNAL_TEST =
            type("signal_test", Signal.class, true);

    private static <T> CarriageEventBus.Type<T> type(String id, Class<T> value, boolean retained) {
        return new CarriageEventBus.Type<>(
                ResourceLocation.fromNamespaceAndPath("lattice", id), value, retained);
    }
}

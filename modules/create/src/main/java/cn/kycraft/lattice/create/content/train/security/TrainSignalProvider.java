package cn.kycraft.lattice.create.content.train.security;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Explicit acquisition contract. Implementations supply only measured channels.
 * A missing optional conveys unavailability, including a missing speed at a possible standstill.
 */
@FunctionalInterface
public interface TrainSignalProvider {
    /** Sample the current source without borrowing measurements from other providers. */
    Input sample();

    /** Equivalent sensors may vote together on one carriage. Empty means manual selection only. */
    default String redundancyGroup() {
        return "";
    }

    /**
     * Clear queued transient events when acquisition ownership changes; retain current levels as
     * baseline.
     */
    default void resetTransientInput() {}

    /**
     * One provider observation. Speed is in kilometres per hour and distance in metres.
     * Game tick is the simulation sample time, or Long.MIN_VALUE for an unstamped input.
     * Preserve the source's direction convention when converting from event-bus speed.
     */
    record Input(
            OptionalDouble speedKph,
            OptionalDouble distanceMeters,
            Optional<String> runningMode,
            OptionalInt locomotiveSignal,
            Optional<Boolean> insulatedJoint,
            long gameTick,
            List<TrainSignalMessage> messages) {
        /**
         * Copies the message list in iteration order. The message objects themselves are shared.
         *
         * @throws NullPointerException if the message list or an element is null
         */
        public Input {
            messages = List.copyOf(messages);
        }

        /**
         * Creates an untimestamped snapshot of the readings with an empty message list.
         *
         * @param speedKph optional measured speed in kilometres per hour
         * @param distanceMeters optional distance in metres
         * @param runningMode optional running mode
         * @param locomotiveSignal optional locomotive indication
         * @param insulatedJoint optional insulated-joint level
         */
        public Input(
                OptionalDouble speedKph,
                OptionalDouble distanceMeters,
                Optional<String> runningMode,
                OptionalInt locomotiveSignal,
                Optional<Boolean> insulatedJoint) {
            this(
                    speedKph,
                    distanceMeters,
                    runningMode,
                    locomotiveSignal,
                    insulatedJoint,
                    Long.MIN_VALUE,
                    List.of());
        }

        /** Stamp the observation without changing its measurements or event list. */
        public Input atTick(long tick) {
            return new Input(
                    speedKph,
                    distanceMeters,
                    runningMode,
                    locomotiveSignal,
                    insulatedJoint,
                    tick,
                    messages);
        }

        /** An unstamped observation with no measured channels or messages. */
        public static Input unavailable() {
            return new Input(
                    OptionalDouble.empty(),
                    OptionalDouble.empty(),
                    Optional.empty(),
                    OptionalInt.empty(),
                    Optional.empty());
        }
    }
}

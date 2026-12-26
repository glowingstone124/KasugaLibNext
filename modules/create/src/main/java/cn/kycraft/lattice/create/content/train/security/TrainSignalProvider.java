package cn.kycraft.lattice.create.content.train.security;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Explicit acquisition contract. No implicit world, mode, signal or gravity lookup. New real-time
 * inputs into LKJ require prior discussion of source, purpose and update cadence.
 */
@FunctionalInterface
public interface TrainSignalProvider {
    /**
     * Reads this provider's acquisition snapshot. A caller that polls the provider can
     * distinguish missing readings from measured zero using the optional fields. The server's
     * {@link TrainSecuritySystem#sample(long)} dispatch barrier consumes published bus events
     * rather than invoking this method.
     *
     * @return the provider's current inputs
     */
    Input sample();

    /**
     * Clear queued transient events when acquisition ownership changes; retain current levels as
     * baseline.
     */
    default void resetTransientInput() {}

    /**
     * A snapshot of the provider's optional readings and ordered extension messages.
     * This speed field is in kilometres per hour; {@link TrainInputEvents.Speed} on the carriage
     * bus uses metres per second.
     *
     * @param speedKph measured speed in kilometres per hour, when available
     * @param distanceMeters measured distance in metres, when available
     * @param runningMode running mode reported by the provider, when available
     * @param locomotiveSignal provider's locomotive-signal indication, when available
     * @param insulatedJoint current insulated-joint level, when available
     * @param gameTick tick associated with this snapshot; the short constructor uses
     *        {@link Long#MIN_VALUE} for an unspecified tick
     * @param messages ordered acquisition messages, stored in an unmodifiable list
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

        /**
         * Copies the readings and ordered messages into a snapshot labelled with a different tick.
         *
         * @param tick game tick to associate with the snapshot
         * @return a new snapshot with the supplied tick
         */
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

        /**
         * Creates an untimestamped snapshot with all readings absent and no messages.
         *
         * @return an empty acquisition snapshot
         */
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

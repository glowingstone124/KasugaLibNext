package cn.kycraft.lattice.create.content.train.device;

/** A wayside edge point receiving committed axle passages from a train's TDS. */
public interface AxlePassageSensor {
    /**
     * Receives a crossing with the metadata supplied by the movement backend. By default this
     * calls {@link #onAxlePassage(TrainDeviceManager, boolean)} once with the same manager and
     * direction. Override this overload to use the carriage identity or reference-axle flags.
     *
     * @param train device manager for the passing train
     * @param towardsPrimary true when the axle crosses toward this edge point's primary side;
     *         false when it crosses toward the opposite side
     * @param reference passage metadata with a signed travel direction ({@code +1} or {@code -1})
     *         and a game tick, or {@code null} when the backend supplies no reference
     */
    default void onAxlePassage(
            TrainDeviceManager train, boolean towardsPrimary, AxleReference reference) {
        onAxlePassage(train, towardsPrimary);
    }

    /**
     * Receives a crossing using only the passing train and the sensor-relative direction.
     * Implement this overload when the response is the same for every axle.
     *
     * @param train device manager for the passing train
     * @param towardsPrimary true for travel toward this edge point's primary side, false for
     *         travel away from it
     */
    void onAxlePassage(TrainDeviceManager train, boolean towardsPrimary);
}

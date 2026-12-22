package cn.kycraft.lattice.rendering.models.uml.dynamic.animation;

import java.util.HashMap;
import java.util.Map;

/**
 * A fixed-size track with at most one event at each integer position.
 * Positions run from zero up to, but excluding, the size passed to the constructor.
 * Use {@link #getEvent(int)} to look up an exact position or {@link #getNextEvent(int)}
 * to find the first occupied position at or after a given position.
 *
 * @param <I> the event value type
 */
public final class EventTrack<I> {
    private final boolean[] hasEvents;
    private final Map<Integer, I> events = new HashMap<>();

    /**
     * Creates an empty track with the given number of positions.
     *
     * @param size the number of positions, which may be zero
     * @throws NegativeArraySizeException if {@code size} is negative
     */
    public EventTrack(int size) {
        this.hasEvents = new boolean[size];
    }

    /**
     * Looks up the event stored at the exact position.
     *
     * @param time the position to look up
     * @return the stored event, or {@code null} if there is no event at that position
     */
    public I getEvent(int time) {
        if (!this.events.containsKey(time)) {
            return null;
        }

        return this.events.get(time);
    }

    /**
     * Stores an event at the exact position, replacing any previous event.
     * Passing {@code null} clears the position.
     *
     * @param time the position to update, from zero to one less than the track size
     * @param event the event to store, or {@code null} to clear the position
     * @throws ArrayIndexOutOfBoundsException if {@code time} is outside the track
     */
    public void setEvent(int time, I event) {
        if (event == null) {
            this.events.remove(time);
            this.hasEvents[time] = false;
            return;
        }
        this.events.put(time, event);
        this.hasEvents[time] = true;
    }

    /**
     * Scans positions in ascending order, including the starting position.
     *
     * @param time the first position to check, from zero to one less than the track size
     * @return the first event found at or after {@code time}
     * @throws ArrayIndexOutOfBoundsException if {@code time} is outside the track or
     * there is no event between {@code time} and the last position, inclusive
     */
    public I getNextEvent(int time) {
        while (!this.hasEvents[time]) {
            time++;
        }

        return getEvent(time);
    }
}

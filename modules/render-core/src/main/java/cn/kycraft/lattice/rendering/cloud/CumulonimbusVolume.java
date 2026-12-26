package cn.kycraft.lattice.rendering.cloud;

import java.util.Objects;

/**
 * Owns the previous and current world poses, wind and simulation clock of one local cloud.
 * Updates and samples are synchronized. Call {@link #tick(double)} to advance wind and time,
 * then hand independent render passes the same interpolated {@link Frame}.
 */
public final class CumulonimbusVolume implements AutoCloseable {
    private CloudPose previous, current;
    private CloudSettings settings;
    private double time, previousTime, windX, windY, windZ;
    private boolean closed;

    /**
     * Starts a stationary cloud at time zero with both interpolation endpoints at the given pose.
     * @param pose center of the cloud base, dimensions and yaw in world space
     * @param settings optical and sampling settings
     * @throws NullPointerException if either argument is null
     */
    public CumulonimbusVolume(CloudPose pose, CloudSettings settings) {
        previous = current = Objects.requireNonNull(pose, "pose");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Advances the simulation clock and translates the pose by wind velocity times elapsed seconds.
     * The pose before this update becomes the start of the next interpolation interval.
     * @param seconds finite nonnegative elapsed seconds
     * @throws IllegalArgumentException if elapsed time, accumulated time or the resulting position is not finite,
     * or elapsed time is negative
     * @throws IllegalStateException if the volume is closed
     */
    public synchronized void tick(double seconds) {
        requireOpen();
        CloudPose.finite(seconds);
        if (seconds < 0) throw new IllegalArgumentException("Cloud time cannot move backwards");
        double nextTime = time + seconds;
        CloudPose.finite(nextTime);
        CloudPose next = current.moveBy(windX * seconds, windY * seconds, windZ * seconds);
        previous = current; current = next;
        previousTime = time; time = nextTime;
    }

    /**
     * Interpolates position, dimensions, yaw and time between the previous and current tick.
     * Reads the current optical settings without advancing the simulation. The last stored interval
     * remains readable after closing.
     * @param partialTick finite interpolation fraction, clamped to [0, 1]
     * @return a frame containing the interpolated pose and time in seconds
     * @throws IllegalArgumentException if the fraction is nonfinite or the interpolated pose is invalid
     */
    public synchronized Frame sample(float partialTick) {
        if (!Float.isFinite(partialTick)) throw new IllegalArgumentException("partialTick must be finite");
        float alpha = Math.clamp(partialTick, 0, 1);
        return new Frame(previous.interpolate(current, alpha), settings, previousTime + (time - previousTime) * alpha);
    }

    /**
     * Returns the current tick endpoint rather than an interpolated position.
     * @return current immutable world pose
     */
    public synchronized CloudPose pose() { return current; }
    /**
     * Replaces both interpolation endpoints with the supplied world pose, so all partial ticks
     * immediately see the new transform. The simulation clock is unchanged.
     * @param value new world pose
     * @throws NullPointerException if the pose is null
     * @throws IllegalStateException if the volume is closed
     */
    public synchronized void pose(CloudPose value) { requireOpen(); previous = current = Objects.requireNonNull(value); }
    /**
     * Places the center of the cloud base at an absolute world position. Both interpolation endpoints adopt the result.
     * @param x new world coordinate along X
     * @param y new world coordinate along Y
     * @param z new world coordinate along Z
     * @throws IllegalArgumentException if the resulting position is nonfinite
     * @throws IllegalStateException if the volume is closed
     */
    public synchronized void moveTo(double x, double y, double z) { pose(current.moveTo(x, y, z)); }
    /**
     * Translates the center of the cloud base by a world-space displacement. Both interpolation endpoints adopt the result.
     * @param x displacement in world units along X
     * @param y displacement in world units along Y
     * @param z displacement in world units along Z
     * @throws IllegalArgumentException if the resulting position is nonfinite
     * @throws IllegalStateException if the volume is closed
     */
    public synchronized void moveBy(double x, double y, double z) { pose(current.moveBy(x, y, z)); }
    /**
     * Adds a yaw rotation to both interpolation endpoints, preserving the base center and dimensions.
     * @param yaw change in yaw, in degrees
     * @throws IllegalArgumentException if the resulting yaw is nonfinite
     * @throws IllegalStateException if the volume is closed
     */
    public synchronized void rotateBy(float yaw) { pose(current.withYaw(current.yaw() + yaw)); }
    /**
     * Multiplies the current dimensions and uses the result at both interpolation endpoints.
     * @param x width multiplier
     * @param y height multiplier
     * @param z depth multiplier
     * @throws IllegalArgumentException if a factor or resulting dimension is outside the supported pose range
     * @throws IllegalStateException if the volume is closed
     */
    public synchronized void scale(float x, float y, float z) { pose(current.scale(x, y, z)); }
    /**
     * Applies optical and sampling parameters to subsequent samples without moving the cloud.
     * @param value replacement settings
     * @throws NullPointerException if the settings are null
     * @throws IllegalStateException if the volume is closed
     */
    public synchronized void settings(CloudSettings value) { requireOpen(); settings = Objects.requireNonNull(value); }
    /**
     * Sets the velocity used on subsequent ticks without immediately moving the cloud.
     * @param x world X velocity in units per second
     * @param y world Y velocity in units per second
     * @param z world Z velocity in units per second
     * @throws IllegalArgumentException if any component is nonfinite
     * @throws IllegalStateException if the volume is closed
     */
    public synchronized void wind(double x, double y, double z) {
        requireOpen(); CloudPose.finite(x); CloudPose.finite(y); CloudPose.finite(z);
        windX = x; windY = y; windZ = z;
    }
    /**
     * Reports whether the volume still accepts updates.
     * @return true until the first close
     */
    public synchronized boolean isAlive() { return !closed; }
    /**
     * Stops further simulation updates. Existing frames and the last stored pose and sample remain
     * readable. Repeated calls have no further effect.
     */
    @Override public synchronized void close() { closed = true; }
    private void requireOpen() { if (closed) throw new IllegalStateException("Cloud volume is closed"); }

    /**
     * Immutable inputs for rendering one local cloud at one instant.
     * @param pose interpolated world-space pose
     * @param settings optical and sampling parameters for this draw
     * @param timeSeconds finite animation time in seconds
     */
    public record Frame(CloudPose pose, CloudSettings settings, double timeSeconds) {
        /**
         * Creates a frame from an explicit pose, settings and animation time.
         * @param pose interpolated world-space pose
         * @param settings optical and sampling parameters for this draw
         * @param timeSeconds finite animation time in seconds
         * @throws NullPointerException if the pose or settings are null
         * @throws IllegalArgumentException if the time is nonfinite
         */
        public Frame { Objects.requireNonNull(pose); Objects.requireNonNull(settings); CloudPose.finite(timeSeconds); }
    }
}

package cn.kycraft.lattice.scene;

import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.Objects;

/** One attachment's local placement and its last captured world frame; owns no host resources. */
public final class ScenePlacement {
    private Vec3 position;
    private Matrix4f transform = new Matrix4f();
    private SceneHost host;
    private ScenePose lastFrame;
    private boolean expired;

    /**
     * Creates a static placement with an identity local transform and the supplied origin.
     *
     * @param position initial world position, in blocks
     * @throws NullPointerException if the origin is null
     * @throws IllegalArgumentException if any component is non-finite
     */
    public ScenePlacement(Vec3 position) { position(position); }

    /**
     * Sets the world origin of a static placement or the local offset of a hosted one.
     * The next sample uses this value; an existing captured frame remains available.
     *
     * @param value finite position in blocks
     * @return this placement
     * @throws NullPointerException if the position is null
     * @throws IllegalArgumentException if any component is non-finite
     */
    public ScenePlacement position(Vec3 value) {
        new ScenePose(value, new Matrix4f());
        position = value;
        return this;
    }

    /**
     * Copies the local affine transform used on subsequent samples. A previously captured
     * frame is retained until a new capture, rebind or expiration.
     *
     * @param value finite, invertible affine transform
     * @return this placement
     * @throws NullPointerException if the matrix is null
     * @throws IllegalArgumentException if the matrix does not define a valid scene pose
     */
    public ScenePlacement transform(Matrix4fc value) {
        new ScenePose(Vec3.ZERO, value);
        transform = new Matrix4f(value);
        return this;
    }

    /**
     * Borrows a host and interprets the existing origin and transform in its coordinate
     * frame. Rebinding clears the last captured frame.
     *
     * @param value moving frame to follow
     * @return this placement
     * @throws IllegalStateException if the placement has already expired
     * @throws NullPointerException if the host is null
     */
    public ScenePlacement follow(SceneHost value) {
        if (expired) throw new IllegalStateException("Scene placement has expired");
        host = Objects.requireNonNull(value);
        lastFrame = null;
        return this;
    }

    /**
     * Reports whether a host has been assigned. This is distinct from whether that host
     * is still alive.
     *
     * @return true if the placement has a host reference
     */
    public boolean followsHost() { return host != null; }

    /**
     * Checks the host when one is present and permanently expires the placement if the
     * host is no longer alive.
     *
     * @return true if the placement is available for sampling
     */
    public boolean isAlive() {
        if (!expired && host != null && !host.isAlive()) expire();
        return !expired;
    }

    /**
     * Samples the current pose and retains it as the main-view frame for later queries.
     *
     * @param partialTick finite interpolation fraction supplied to the host
     * @return captured world pose, or null if the placement expired
     * @throws IllegalArgumentException if the fraction is non-finite
     */
    public @Nullable ScenePose capture(float partialTick) {
        return lastFrame = sample(partialTick);
    }

    /**
     * Computes a world pose from the current local placement and optional host. Sampling
     * another view leaves the captured frame intact unless loss of the host expires it.
     *
     * @param partialTick finite interpolation fraction supplied to the host
     * @return sampled world pose, or null if the placement or its host has expired
     * @throws IllegalArgumentException if the fraction is non-finite
     */
    public @Nullable ScenePose sample(float partialTick) {
        if (!Float.isFinite(partialTick)) throw new IllegalArgumentException("Invalid partial tick");
        if (!isAlive()) return null;
        ScenePose next;
        if (host == null) next = new ScenePose(position, transform);
        else {
            var root = host.pose(partialTick);
            if (root == null) { expire(); return null; }
            next = root.compose(position, transform);
        }
        return next;
    }

    /**
     * Reads the most recent capture without sampling the host.
     *
     * @return retained pose, or null before capture, after rebinding or after expiry
     */
    public @Nullable ScenePose lastFrame() { return lastFrame; }
    /**
     * Permanently marks the placement unavailable and releases its captured frame. The
     * borrowed host remains owned by its caller.
     */
    public void expire() { expired = true; lastFrame = null; }
}

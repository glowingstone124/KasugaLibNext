package cn.kycraft.lattice.rendering.effect.builtin.cloud;

import cn.kycraft.lattice.rendering.cloud.CloudPose;
import cn.kycraft.lattice.rendering.cloud.CloudSettings;
import cn.kycraft.lattice.rendering.cloud.CumulonimbusVolume;
import cn.kycraft.lattice.rendering.effect.RenderEffect;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A placeable, removable world effect. Tick ownership belongs to the existing effect runtime. */
public final class CumulonimbusCloud implements RenderEffect, AutoCloseable {
    private final CumulonimbusVolume volume;

    /**
     * Creates a cumulonimbus cloud from a pose and settings.
     *
     * @param pose initial cloud pose
     * @param settings cloud settings
     */
    public CumulonimbusCloud(CloudPose pose, CloudSettings settings) { volume = new CumulonimbusVolume(pose, settings); }

    /**
     * Creates a default cumulonimbus cloud at a world position.
     *
     * @param baseCenter initial cloud base center
     */
    public CumulonimbusCloud(Vec3 baseCenter) { this(CloudPose.at(baseCenter.x, baseCenter.y, baseCenter.z), CloudSettings.CUMULONIMBUS); }

    /**
     * Returns the underlying cloud volume.
     *
     * @return underlying cloud volume
     */
    public CumulonimbusVolume volume() { return volume; }

    /**
     * Returns the current cloud pose.
     *
     * @return current cloud pose
     */
    public CloudPose pose() { return volume.pose(); }

    /**
     * Moves the cloud to a world position.
     *
     * @param x target X coordinate
     * @param y target Y coordinate
     * @param z target Z coordinate
     */
    public void moveTo(double x, double y, double z) { volume.moveTo(x, y, z); }

    /**
     * Moves the cloud by a world-space offset.
     *
     * @param x X offset
     * @param y Y offset
     * @param z Z offset
     */
    public void moveBy(double x, double y, double z) { volume.moveBy(x, y, z); }

    /**
     * Rotates the cloud around its vertical axis.
     *
     * @param yaw yaw rotation in degrees
     */
    public void rotateBy(float yaw) { volume.rotateBy(yaw); }

    /**
     * Scales the cloud volume.
     *
     * @param x X scale
     * @param y Y scale
     * @param z Z scale
     */
    public void scale(float x, float y, float z) { volume.scale(x, y, z); }

    /**
     * Applies a wind vector to the cloud.
     *
     * @param x wind X component
     * @param y wind Y component
     * @param z wind Z component
     */
    public void wind(double x, double y, double z) { volume.wind(x, y, z); }

    /**
     * Replaces the cloud settings.
     *
     * @param value new cloud settings
     */
    public void settings(CloudSettings value) { volume.settings(value); }
    /**
     * Advances the volume by one twentieth of a second and applies its wind; the level does not supply the elapsed time.
     *
     * @param level client level associated with the effect tick
     * @throws IllegalStateException if the cloud is closed
     */
    @Override public void tick(ClientLevel level) { volume.tick(1.0 / 20); }
    /**
     * Reports whether the backing volume is still open.
     *
     * @return true until the volume is closed
     */
    @Override public boolean isAlive() { return volume.isAlive(); }
    /**
     * Checks the global cloud-effects switch, then tests the interpolated cloud bounds against the near and side planes of the camera frustum.
     *
     * @param context render camera and its projection/model-view matrices
     * @param partialTick interpolation fraction for this render
     * @return whether cloud effects are enabled and the volume passes the frustum test
     */
    @Override public boolean isVisible(WorldRenderPipelineContext context, float partialTick) {
        if (!CloudEffects.isEnabled()) return false;
        var camera = context.camera().getPosition();
        return volume.sample(partialTick).pose().isVisible(
                new org.joml.Matrix4f(context.projectionMatrix()).mul(context.modelViewMatrix()), camera.x, camera.y, camera.z);
    }
    /**
     * Samples the center of the cloud, half its height above the base.
     *
     * @param partialTick finite interpolation fraction, clamped to the tick interval
     * @return the interpolated world-space center in blocks
     * @throws IllegalArgumentException if the fraction is nonfinite
     */
    @Override public Vec3 position(float partialTick) {
        var pose = volume.sample(partialTick).pose();
        return new Vec3(pose.x(), pose.y() + pose.height() * .5, pose.z());
    }
    /**
     * Computes the axis-aligned box enclosing the sampled yaw-rotated footprint and full cloud height.
     *
     * @param partialTick finite interpolation fraction, clamped to the tick interval
     * @return a world-space axis-aligned bounding box
     * @throws IllegalArgumentException if the fraction is nonfinite
     */
    @Override public AABB bounds(float partialTick) {
        var bounds = volume.sample(partialTick).pose().bounds();
        return new AABB(bounds.minX(), bounds.minY(), bounds.minZ(), bounds.maxX(), bounds.maxY(), bounds.maxZ());
    }
    /**
     * Closes the volume. The effect is no longer alive; its last interval remains available for sampling.
     */
    @Override public void close() { volume.close(); }
}

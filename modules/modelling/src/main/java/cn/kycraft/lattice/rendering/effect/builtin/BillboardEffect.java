package cn.kycraft.lattice.rendering.effect.builtin;

import cn.kycraft.lattice.rendering.effect.RenderEffect;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/** A configurable camera-facing textured quad with simple client-side motion. */
public final class BillboardEffect implements RenderEffect {
    private final ResourceLocation texture;
    private final int lifetime;
    private final float startSize;
    private final float endSize;
    private final Color startColor;
    private final Color endColor;
    private final double gravity;
    private final double drag;
    private final float startRotation;
    private final float rotationSpeed;

    private Vec3 previousPosition;
    private Vec3 position;
    private Vec3 velocity;
    private int age;

    private BillboardEffect(Builder builder) {
        this.texture = builder.texture;
        this.previousPosition = builder.position;
        this.position = builder.position;
        this.velocity = builder.velocity;
        this.lifetime = builder.lifetime;
        this.startSize = builder.startSize;
        this.endSize = builder.endSize;
        this.startColor = builder.startColor;
        this.endColor = builder.endColor;
        this.gravity = builder.gravity;
        this.drag = builder.drag;
        this.startRotation = builder.startRotation;
        this.rotationSpeed = builder.rotationSpeed;
    }

    /**
     * Creates a billboard effect builder.
     *
     * @param texture billboard texture
     * @param position initial world position
     * @return new effect builder
     */
    public static Builder builder(ResourceLocation texture, Vec3 position) {
        return new Builder(texture, position);
    }

    @Override
    public void tick(ClientLevel level) {
        previousPosition = position;
        position = position.add(velocity);
        velocity = new Vec3(velocity.x * drag, velocity.y * drag - gravity, velocity.z * drag);
        age++;
    }

    @Override
    public boolean isAlive() {
        return age < lifetime;
    }

    @Override
    public Vec3 position(float partialTick) {
        return previousPosition.lerp(position, Mth.clamp(partialTick, 0.0f, 1.0f));
    }

    @Override
    public double distanceToSqr(float partialTick, Vec3 observer) {
        float progress = Mth.clamp(partialTick, 0.0f, 1.0f);
        double deltaX = Mth.lerp(progress, previousPosition.x, position.x) - observer.x;
        double deltaY = Mth.lerp(progress, previousPosition.y, position.y) - observer.y;
        double deltaZ = Mth.lerp(progress, previousPosition.z, position.z) - observer.z;
        return deltaX * deltaX + deltaY * deltaY + deltaZ * deltaZ;
    }

    @Override
    public AABB bounds(float partialTick) {
        Vec3 center = position(partialTick);
        double radius = Math.max(startSize, endSize) * Math.sqrt(2.0) * 0.5;
        return new AABB(
                center.x - radius, center.y - radius, center.z - radius,
                center.x + radius, center.y + radius, center.z + radius
        );
    }

    /**
     * Returns the billboard texture.
     *
     * @return texture resource id
     */
    public ResourceLocation texture() {
        return texture;
    }

    /**
     * Moves the effect to a new world position and resets interpolation for the frame.
     *
     * @param position new world position
     */
    public void moveTo(Vec3 position) {
        this.position = Objects.requireNonNull(position, "position");
        previousPosition = position;
    }

    /**
     * Returns the interpolated billboard size.
     *
     * @param partialTick fraction of the current client tick
     * @return interpolated size
     */
    public float size(float partialTick) {
        return Mth.lerp(progress(partialTick), startSize, endSize);
    }

    /**
     * Returns the interpolated billboard rotation in radians.
     *
     * @param partialTick fraction of the current client tick
     * @return rotation in radians
     */
    public float rotation(float partialTick) {
        return startRotation + (age + partialTick) * rotationSpeed;
    }

    /**
     * Returns the interpolated billboard color.
     *
     * @param partialTick fraction of the current client tick
     * @return interpolated color
     */
    public Color color(float partialTick) {
        return Color.lerp(startColor, endColor, progress(partialTick));
    }

    /**
     * Returns the normalized lifetime progress.
     *
     * @param partialTick fraction of the current client tick
     * @return progress clamped to the range from zero to one
     */
    public float progress(float partialTick) {
        return Mth.clamp((age + partialTick) / lifetime, 0.0f, 1.0f);
    }

    /**
     * Returns the number of ticks elapsed since spawning.
     *
     * @return elapsed tick count
     */
    public int age() {
        return age;
    }

    /**
     * Returns the configured lifetime in ticks.
     *
     * @return lifetime in ticks
     */
    public int lifetime() {
        return lifetime;
    }

    /**
     * An RGBA color with components clamped to the range from zero to one.
     *
     * @param red red component
     * @param green green component
     * @param blue blue component
     * @param alpha alpha component
     */
    public record Color(float red, float green, float blue, float alpha) {
        /**
         * Clamps all color components to their valid range.
         *
         * @param red red component
         * @param green green component
         * @param blue blue component
         * @param alpha alpha component
         */
        public Color {
            red = Mth.clamp(red, 0.0f, 1.0f);
            green = Mth.clamp(green, 0.0f, 1.0f);
            blue = Mth.clamp(blue, 0.0f, 1.0f);
            alpha = Mth.clamp(alpha, 0.0f, 1.0f);
        }

        /**
         * Interpolates between two colors.
         *
         * @param from starting color
         * @param to ending color
         * @param progress interpolation progress
         * @return interpolated color
         */
        public static Color lerp(Color from, Color to, float progress) {
            return new Color(
                    Mth.lerp(progress, from.red, to.red),
                    Mth.lerp(progress, from.green, to.green),
                    Mth.lerp(progress, from.blue, to.blue),
                    Mth.lerp(progress, from.alpha, to.alpha)
            );
        }
    }

    /** Builder for a configurable billboard effect. */
    public static final class Builder {
        private final ResourceLocation texture;
        private final Vec3 position;
        private Vec3 velocity = Vec3.ZERO;
        private int lifetime = 20;
        private float startSize = 1.0f;
        private float endSize = 1.0f;
        private Color startColor = new Color(1, 1, 1, 1);
        private Color endColor = new Color(1, 1, 1, 0);
        private double gravity;
        private double drag = 1.0;
        private float startRotation;
        private float rotationSpeed;

        private Builder(ResourceLocation texture, Vec3 position) {
            this.texture = Objects.requireNonNull(texture, "texture");
            this.position = Objects.requireNonNull(position, "position");
        }

        /**
         * Sets the initial velocity.
         *
         * @param value initial velocity in blocks per tick
         * @return this builder
         */
        public Builder velocity(Vec3 value) {
            velocity = Objects.requireNonNull(value, "velocity");
            return this;
        }

        /**
         * Sets the effect lifetime.
         *
         * @param ticks lifetime in client ticks
         * @return this builder
         */
        public Builder lifetime(int ticks) {
            if (ticks <= 0) throw new IllegalArgumentException("lifetime must be positive");
            lifetime = ticks;
            return this;
        }

        /**
         * Sets the start and end sizes.
         *
         * @param start size at spawn
         * @param end size at expiry
         * @return this builder
         */
        public Builder size(float start, float end) {
            if (start < 0 || end < 0) throw new IllegalArgumentException("billboard size cannot be negative");
            startSize = start;
            endSize = end;
            return this;
        }

        /**
         * Sets the start and end colors.
         *
         * @param start color at spawn
         * @param end color at expiry
         * @return this builder
         */
        public Builder color(Color start, Color end) {
            startColor = Objects.requireNonNull(start, "startColor");
            endColor = Objects.requireNonNull(end, "endColor");
            return this;
        }

        /**
         * Sets gravity and velocity drag.
         *
         * @param gravity vertical acceleration applied each tick
         * @param drag velocity multiplier applied each tick
         * @return this builder
         */
        public Builder motion(double gravity, double drag) {
            if (drag < 0) throw new IllegalArgumentException("drag cannot be negative");
            this.gravity = gravity;
            this.drag = drag;
            return this;
        }

        /**
         * Sets the start rotation and rotation speed in radians.
         *
         * @param start starting rotation in radians
         * @param speed rotation speed in radians per tick
         * @return this builder
         */
        public Builder rotation(float start, float speed) {
            startRotation = start;
            rotationSpeed = speed;
            return this;
        }

        /**
         * Builds the configured billboard effect.
         *
         * @return new billboard effect
         */
        public BillboardEffect build() {
            return new BillboardEffect(this);
        }
    }
}

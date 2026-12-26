package cn.kycraft.lattice.rendering.effect.builtin.blackhole;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * Immutable world-space parameters for one screen-space black-hole lens.
 *
 * @param id effect id
 * @param position world-space position
 * @param eventHorizonRadius event-horizon radius
 * @param influenceRadius outer influence radius
 * @param distortionStrength lens distortion strength
 * @param accretionRadius accretion-disk radius
 * @param accretionWidth accretion-disk width
 * @param glowStrength glow strength
 * @param chromaticAberration chromatic-aberration strength
 * @param rotationSpeed disk rotation speed
 * @param glowColor glow color
 * @param depthTest whether depth testing is enabled
 * @param accretionDiskTilt normalized disk tilt
 */
public record BlackHoleEffect(
        ResourceLocation id,
        Vec3 position,
        float eventHorizonRadius,
        float influenceRadius,
        float distortionStrength,
        float accretionRadius,
        float accretionWidth,
        float glowStrength,
        float chromaticAberration,
        float rotationSpeed,
        Color glowColor,
        boolean depthTest,
        float accretionDiskTilt
) {
    /**
     * Validates and creates an immutable black-hole effect definition.
     *
     * @param id effect id
     * @param position world-space position
     * @param eventHorizonRadius event-horizon radius
     * @param influenceRadius outer influence radius
     * @param distortionStrength lens distortion strength
     * @param accretionRadius accretion-disk radius
     * @param accretionWidth accretion-disk width
     * @param glowStrength glow strength
     * @param chromaticAberration chromatic-aberration strength
     * @param rotationSpeed disk rotation speed
     * @param glowColor glow color
     * @param depthTest whether depth testing is enabled
     * @param accretionDiskTilt normalized disk tilt
     */
    public BlackHoleEffect {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(position, "position");
        Objects.requireNonNull(glowColor, "glowColor");
        positive(eventHorizonRadius, "eventHorizonRadius");
        atLeast(influenceRadius, 1.0f, "influenceRadius");
        nonNegative(distortionStrength, "distortionStrength");
        atLeast(accretionRadius, 1.0f, "accretionRadius");
        positive(accretionWidth, "accretionWidth");
        nonNegative(glowStrength, "glowStrength");
        nonNegative(chromaticAberration, "chromaticAberration");
        finite(rotationSpeed, "rotationSpeed");
        positive(accretionDiskTilt, "accretionDiskTilt");
        if (accretionDiskTilt > 1.0f) {
            throw new IllegalArgumentException("accretionDiskTilt must not exceed 1.0");
        }
    }

    /**
     * Creates a builder with the required effect identity and position.
     *
     * @param id effect id
     * @param position world-space position
     * @return new effect builder
     */
    public static Builder builder(ResourceLocation id, Vec3 position) {
        return new Builder(id, position);
    }

    /**
     * Copies this effect into a mutable builder.
     *
     * @return builder initialized from this effect
     */
    public Builder toBuilder() {
        return new Builder(this);
    }

    private static void positive(float value, String name) {
        finite(value, name);
        if (value <= 0) throw new IllegalArgumentException(name + " must be positive");
    }

    private static void nonNegative(float value, String name) {
        finite(value, name);
        if (value < 0) throw new IllegalArgumentException(name + " must not be negative");
    }

    private static void atLeast(float value, float minimum, String name) {
        finite(value, name);
        if (value < minimum) throw new IllegalArgumentException(name + " must be at least " + minimum);
    }

    private static void finite(float value, String name) {
        if (!Float.isFinite(value)) throw new IllegalArgumentException(name + " must be finite");
    }

    /**
     * RGB glow color.
     *
     * @param red red component
     * @param green green component
     * @param blue blue component
     */
    public record Color(float red, float green, float blue) {
        /**
         * Validates a non-negative RGB color.
         *
         * @param red red component
         * @param green green component
         * @param blue blue component
         */
        public Color {
            nonNegative(red, "red");
            nonNegative(green, "green");
            nonNegative(blue, "blue");
        }
    }

    /** Builder for a black-hole effect definition. */
    public static final class Builder {
        private final ResourceLocation id;
        private Vec3 position;
        private float eventHorizonRadius = 1.0f;
        private float influenceRadius = 4.0f;
        private float distortionStrength = 0.7f;
        private float accretionRadius = 1.65f;
        private float accretionWidth = 0.28f;
        private float glowStrength = 1.3f;
        private float chromaticAberration = 0.025f;
        private float rotationSpeed = 1.0f;
        private Color glowColor = new Color(1.0f, 0.32f, 0.06f);
        private boolean depthTest = true;
        private float accretionDiskTilt = 1.0f;

        private Builder(ResourceLocation id, Vec3 position) {
            this.id = Objects.requireNonNull(id, "id");
            this.position = Objects.requireNonNull(position, "position");
        }

        private Builder(BlackHoleEffect effect) {
            id = effect.id;
            position = effect.position;
            eventHorizonRadius = effect.eventHorizonRadius;
            influenceRadius = effect.influenceRadius;
            distortionStrength = effect.distortionStrength;
            accretionRadius = effect.accretionRadius;
            accretionWidth = effect.accretionWidth;
            glowStrength = effect.glowStrength;
            chromaticAberration = effect.chromaticAberration;
            rotationSpeed = effect.rotationSpeed;
            glowColor = effect.glowColor;
            depthTest = effect.depthTest;
            accretionDiskTilt = effect.accretionDiskTilt;
        }

        /**
         * Sets the world-space position.
         *
         * @param value world-space position
         * @return this builder
         */
        public Builder position(Vec3 value) { position = Objects.requireNonNull(value); return this; }
        /**
         * Sets the event-horizon radius.
         *
         * @param value event-horizon radius
         * @return this builder
         */
        public Builder eventHorizonRadius(float value) { eventHorizonRadius = value; return this; }
        /**
         * Sets the outer influence multiplier relative to the event-horizon radius.
         *
         * @param value outer influence multiplier
         * @return this builder
         */
        public Builder influenceRadius(float value) { influenceRadius = value; return this; }
        /**
         * Sets the lens distortion strength.
         *
         * @param value lens distortion strength
         * @return this builder
         */
        public Builder distortionStrength(float value) { distortionStrength = value; return this; }
        /**
         * Sets the accretion-ring center relative to the event-horizon radius.
         *
         * @param value ring center radius
         * @return this builder
         */
        public Builder accretionRadius(float value) { accretionRadius = value; return this; }
        /**
         * Sets the accretion-ring half-width relative to the event-horizon radius.
         *
         * @param value ring half-width
         * @return this builder
         */
        public Builder accretionWidth(float value) { accretionWidth = value; return this; }
        /**
         * Sets the glow strength.
         *
         * @param value glow strength
         * @return this builder
         */
        public Builder glowStrength(float value) { glowStrength = value; return this; }
        /**
         * Sets the RGB separation relative to the event-horizon radius.
         *
         * @param value chromatic-aberration strength
         * @return this builder
         */
        public Builder chromaticAberration(float value) { chromaticAberration = value; return this; }
        /**
         * Sets the disk rotation speed.
         *
         * @param value disk rotation speed
         * @return this builder
         */
        public Builder rotationSpeed(float value) { rotationSpeed = value; return this; }
        /**
         * Sets the glow color.
         *
         * @param value glow color
         * @return this builder
         */
        public Builder glowColor(Color value) { glowColor = Objects.requireNonNull(value); return this; }
        /**
         * Sets whether depth testing is enabled.
         *
         * @param value whether depth testing is enabled
         * @return this builder
         */
        public Builder depthTest(boolean value) { depthTest = value; return this; }
        /**
         * Sets the screen-space minor-to-major disk axis ratio.
         *
         * @param value disk tilt from edge-on to face-on
         * @return this builder
         */
        public Builder accretionDiskTilt(float value) { accretionDiskTilt = value; return this; }

        /**
         * Builds the validated effect definition.
         *
         * @return immutable black-hole effect
         */
        public BlackHoleEffect build() {
            return new BlackHoleEffect(
                    id, position, eventHorizonRadius, influenceRadius, distortionStrength,
                    accretionRadius, accretionWidth, glowStrength, chromaticAberration,
                    rotationSpeed, glowColor, depthTest, accretionDiskTilt
            );
        }
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic.tick_loop;

import lombok.Getter;
import lombok.Setter;

/**
 * One limit for each offset, rotation and scale axis of a {@link PendingTransform}.
 * Offset and scale axes start with unrestricted ranges; rotation axes start with
 * inclusive bounds of &minus;&pi; and &pi; radians.
 */
@Getter
@Setter
public final class TransformLimitation {
    private LimitComponent offsetX = LimitComponent.free();
    private LimitComponent offsetY = LimitComponent.free();
    private LimitComponent offsetZ = LimitComponent.free();
    private LimitComponent rotationX = LimitComponent.rotation();
    private LimitComponent rotationY = LimitComponent.rotation();
    private LimitComponent rotationZ = LimitComponent.rotation();
    private LimitComponent scaleX = LimitComponent.free();
    private LimitComponent scaleY = LimitComponent.free();
    private LimitComponent scaleZ = LimitComponent.free();

    /**
     * A scalar axis limit that either clamps a value to an inclusive interval or
     * supplies a fixed value in locked mode.
     */
    @Setter
    @Getter
    public static final class LimitComponent {
        private float min;
        private float max;
        private float lockValue;
        private boolean locked;

        private LimitComponent(float lock) {
            this.lock(lock);
        }

        /**
         * Creates an unlocked limit with the given inclusive bounds.
         *
         * @param min lower bound used when processing a value
         * @param max upper bound used when processing a value
         */
        public LimitComponent(float min, float max) {
            this.range(min, max);
        }

        /**
         * Creates a limit that supplies a fixed value.
         *
         * @param lock the fixed value
         * @return a new locked limit
         */
        public static LimitComponent lockOn(float lock) {
            return new LimitComponent(lock);
        }

        /**
         * Creates an unlocked limit with a positive lower bound.
         *
         * @return a new limit with bounds {@code 1e-10f} and positive infinity
         */
        public static LimitComponent positive() {
            return new LimitComponent(0.0000000001F, Float.POSITIVE_INFINITY);
        }

        /**
         * Creates an unlocked limit for Euler rotation.
         *
         * @return a new limit with bounds &minus;&pi; and &pi; radians
         */
        public static LimitComponent rotation() {
            return new LimitComponent(-3.1415926535897932614F, 3.1415926535897932614F);
        }

        /**
         * Creates an unlocked limit spanning the full floating-point interval.
         *
         * @return a new limit with bounds negative infinity and positive infinity
         */
        public static LimitComponent free() {
            return new LimitComponent(Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY);
        }

        /**
         * Stores both bounds verbatim and switches to unlocked mode. Range validation occurs when
         * {@link #process(float)} next clamps a value.
         *
         * @param min lower bound used when processing a value
         * @param max upper bound used when processing a value
         */
        public void range(float min, float max) {
            this.min = min;
            this.max = max;
            this.locked = false;
        }

        /**
         * Switches to locked mode so that processing supplies the fixed value.
         *
         * @param lockValue the fixed value
         */
        public void lock(float lockValue) {
            this.lockValue = lockValue;
            this.locked = true;
        }

        /**
         * Returns the stored fixed value when locked. When unlocked, clamps the input to the stored
         * interval; a NaN input with valid bounds remains NaN.
         *
         * @param value the value to clamp when unlocked
         * @return the fixed value when locked, or {@code value} clamped to the inclusive bounds
         * @throws IllegalArgumentException if unlocked and the stored bounds do not form a valid range
         */
        public float process(float value) {
            if (this.locked) {
                return this.lockValue;
            }

            return Math.clamp(value, this.min, this.max);
        }
    }
}

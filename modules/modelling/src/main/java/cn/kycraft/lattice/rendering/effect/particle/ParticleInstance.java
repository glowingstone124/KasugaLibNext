package cn.kycraft.lattice.rendering.effect.particle;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter.PositionRule;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Passive transformable render instance. It has no mandatory tick; movement only occurs when an
 * external caller, a group controller or an explicitly installed behavior changes its state.
 */
public final class ParticleInstance {
    private Transform transform;
    private Vector3f velocity;
    private Vector4f color;
    private float[] attributes;
    private ParticleBehavior behavior;
    private boolean visible;

    private ParticleInstance(Builder builder) {
        transform = builder.transform.copy();
        velocity = new Vector3f(builder.velocity);
        color = new Vector4f(builder.color);
        attributes = builder.attributes.clone();
        behavior = builder.behavior;
        visible = builder.visible;
    }

    /**
     * Starts a visible particle at a copy of the supplied transform. Its default velocity is zero,
     * its color is opaque white and it has no attributes or behavior.
     *
     * @param transform initial particle transform
     * @return a fresh builder
     */
    public static Builder builder(Transform transform) {
        return new Builder(transform);
    }

    /**
     * Copies the current particle transform.
     *
     * @return an independent transform
     */
    public synchronized Transform transform() {
        return transform.copy();
    }

    /**
     * Replaces the transform with a copy of the supplied value.
     *
     * @param value new transform
     */
    public synchronized void transform(Transform value) {
        transform = Objects.requireNonNull(value, "value").copy();
    }

    /**
     * Applies a mutation to a private transform copy and commits it atomically.
     *
     * <p>A throwing callback does not commit the working copy. Do not retain it: after a
     * successful return it becomes the stored transform.
     *
     * @param mutation operation to apply to the working copy
     */
    public synchronized void transform(Consumer<Transform> mutation) {
        Transform next = transform.copy();
        Objects.requireNonNull(mutation, "mutation").accept(next);
        transform = next;
    }

    /**
     * Copies the current velocity.
     *
     * @return an independent velocity vector
     */
    public synchronized Vector3f velocity() {
        return new Vector3f(velocity);
    }

    /**
     * Replaces the stored velocity with a copy.
     *
     * @param value new velocity
     */
    public synchronized void velocity(Vector3f value) {
        velocity = new Vector3f(Objects.requireNonNull(value, "value"));
    }

    /**
     * Copies the current color.
     *
     * @return an independent RGBA vector
     */
    public synchronized Vector4f color() {
        return new Vector4f(color);
    }

    /**
     * Replaces the stored color with a copy.
     *
     * @param value new color
     */
    public synchronized void color(Vector4f value) {
        color = new Vector4f(Objects.requireNonNull(value, "value"));
    }

    /**
     * Copies the current custom attributes.
     *
     * @return an independent attribute array
     */
    public synchronized float[] attributes() {
        return attributes.clone();
    }

    /**
     * Replaces the stored custom attributes with a copy.
     *
     * @param values new custom attributes
     */
    public synchronized void attributes(float... values) {
        attributes = Objects.requireNonNull(values, "values").clone();
    }

    /**
     * Reports whether this instance is eligible for visibility-filtered packing.
     *
     * @return the instance visibility flag
     */
    public synchronized boolean visible() {
        return visible;
    }

    /**
     * Changes the visibility flag without removing the instance from its group.
     *
     * @param value true to allow visibility-filtered packing
     */
    public synchronized void visible(boolean value) {
        visible = value;
    }

    /**
     * Reads the optional object-level update callback.
     *
     * @return the installed behavior, or null when absent
     */
    public synchronized ParticleBehavior behavior() {
        return behavior;
    }

    /**
     * Installs or clears the per-instance group-update callback.
     *
     * @param value behavior to invoke, or null to clear it
     */
    public synchronized void behavior(ParticleBehavior value) {
        behavior = value;
    }

    synchronized ParticleSnapshot snapshot(long id) {
        return new ParticleSnapshot(id, transform, velocity, color, attributes, visible);
    }

    synchronized void apply(ParticleUpdate update) {
        transform = update.transformValue().copy();
        velocity = new Vector3f(update.velocityValue());
        color = new Vector4f(update.colorValue());
        attributes = update.attributeValues().clone();
        visible = update.visibleValue();
    }

    synchronized void write(long id, ParticleInstanceBuffer destination, boolean visibleOnly) {
        if (visibleOnly && !visible) return;
        destination.put(id, transform, velocity, color, attributes, visible);
    }

    synchronized void writeVisible(long id, ParticleInstanceBuffer destination, PositionRule rule) {
        if (!visible) return;
        Matrix4f matrix = transform.transform();
        if (rule == PositionRule.ALL || rule.test(matrix.m30(), matrix.m31(), matrix.m32())) {
            destination.put(id, transform, velocity, color, attributes, true);
        }
    }

    synchronized void apply(
            ParticleInstanceBuffer source,
            int index,
            org.joml.Matrix4f matrix
    ) {
        source.matrix(index, matrix);
        transform.set(matrix);
        source.velocity(index, velocity);
        source.color(index, color);
        int attributeCount = source.attributeCount(index);
        if (attributes.length != attributeCount) attributes = new float[attributeCount];
        for (int attribute = 0; attribute < attributeCount; attribute++) {
            attributes[attribute] = source.attribute(index, attribute);
        }
        visible = source.visible(index);
    }

    /**
     * Builds a particle instance from an initial transform and optional render and behavior state.
     */
    public static final class Builder {
        private final Transform transform;
        private Vector3f velocity = new Vector3f();
        private Vector4f color = new Vector4f(1, 1, 1, 1);
        private float[] attributes = new float[0];
        private ParticleBehavior behavior;
        private boolean visible = true;

        private Builder(Transform transform) {
            this.transform = Objects.requireNonNull(transform, "transform").copy();
        }

        /**
         * Copies the initial velocity.
         *
         * @param value initial velocity
         * @return this builder
         */
        public Builder velocity(Vector3f value) {
            velocity = new Vector3f(Objects.requireNonNull(value, "value"));
            return this;
        }

        /**
         * Copies the initial color.
         *
         * @param value initial RGBA color
         * @return this builder
         */
        public Builder color(Vector4f value) {
            color = new Vector4f(Objects.requireNonNull(value, "value"));
            return this;
        }

        /**
         * Copies the initial attribute values.
         *
         * @param values ordered custom attributes
         * @return this builder
         */
        public Builder attributes(float... values) {
            attributes = Objects.requireNonNull(values, "values").clone();
            return this;
        }

        /**
         * Sets the behavior invoked during object-level group updates.
         *
         * @param value non-null callback
         * @return this builder
         */
        public Builder behavior(ParticleBehavior value) {
            behavior = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Sets the initial visibility flag.
         *
         * @param value true to allow this instance into visible batches
         * @return this builder
         */
        public Builder visible(boolean value) {
            visible = value;
            return this;
        }

        /**
         * Builds a particle with private copies of its transform, velocity, color and attributes;
         * a configured behavior is retained by reference.
         *
         * @return a new particle instance
         */
        public ParticleInstance build() {
            return new ParticleInstance(this);
        }
    }
}

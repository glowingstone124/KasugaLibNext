package cn.kycraft.lattice.rendering.effect.particle;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.client.multiplayer.ClientLevel;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * A placeable, continuously emitting source for one particle group.
 *
 * <p>Source parameters are copied into each new particle, so changing a source affects later
 * emissions without retroactively changing particles that are already alive.</p>
 */
public final class ParticleSource implements AutoCloseable {
    private final ParticleGroup target;
    private final AtomicBoolean closed = new AtomicBoolean();
    private Transform transform;
    private float emissionRate;
    private ParticleType particleType;
    private Vector3f initialVelocity;
    private boolean affectedByGravity;
    private Vector3f gravity;
    private Vector4f color;
    private Vector3f size;
    private Vector3f rotation;
    private int lifetimeTicks;
    private ParticleOperator operator;
    private boolean active;
    private double emissionCarry;
    private long emittedCount;

    /**
     * Creates a source for a group. It copies transform and vector settings and retains the
     * factory and operator. Construction does not emit a particle or schedule updates.
     *
     * @param target group to receive emitted instances
     * @param settings initial emitter configuration
     */
    public ParticleSource(ParticleGroup target, Settings settings) {
        this.target = Objects.requireNonNull(target, "target");
        Settings value = Objects.requireNonNull(settings, "settings");
        transform = value.transform();
        emissionRate = value.emissionRate();
        particleType = value.particleType();
        initialVelocity = value.initialVelocity();
        affectedByGravity = value.affectedByGravity();
        gravity = value.gravity();
        color = value.color();
        size = value.size();
        rotation = value.rotation();
        lifetimeTicks = value.lifetimeTicks();
        operator = value.operator();
        active = value.active();
    }

    /**
     * Emits according to the configured particles-per-tick density.
     *
     * <p>A paused, closed or zero-rate source produces nothing. Otherwise each call adds the rate
     * to the carried fraction and emits the whole part.
     *
     * @param level client level for this update; the emission calculation does not read it
     */
    public void update(ClientLevel level) {
        List<SpawnPlan> plans;
        synchronized (this) {
            if (closed.get() || !active || emissionRate == 0) return;
            emissionCarry += emissionRate;
            int count = (int) Math.floor(emissionCarry);
            emissionCarry -= count;
            if (count == 0) return;
            plans = plans(count);
        }
        plans.forEach(this::spawn);
    }

    /**
     * Emits an immediate burst independently of the continuous emission rate.
     *
     * <p>Pausing continuous emission does not disable bursts. A burst leaves the carried fraction
     * unchanged.
     *
     * @param count number of instances to request, including zero
     * @return an unmodifiable list of handles in emission order
     * @throws IllegalArgumentException if the count is negative
     * @throws IllegalStateException if this source is closed
     */
    public List<ParticleHandle> burst(int count) {
        if (count < 0) throw new IllegalArgumentException("count must be non-negative");
        List<SpawnPlan> plans;
        synchronized (this) {
            requireOpen();
            plans = plans(count);
        }
        List<ParticleHandle> result = new ArrayList<>(count);
        plans.forEach(plan -> result.add(spawn(plan)));
        return List.copyOf(result);
    }

    /**
     * Copies the base transform for later emissions, before the extra source rotation and scale.
     *
     * @return an independent transform
     */
    public synchronized Transform transform() {
        return transform.copy();
    }

    /**
     * Copies the base transform used for later emissions.
     *
     * @param value base transform to copy
     * @return this source
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource transform(Transform value) {
        requireOpen();
        transform = Objects.requireNonNull(value, "value").copy();
        return this;
    }

    /**
     * Changes the translation of the base transform without replacing its rotation or scale.
     *
     * @param value new position
     * @return this source
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource position(Vector3f value) {
        requireOpen();
        transform.setPosition(Objects.requireNonNull(value, "value"));
        return this;
    }

    /**
     * Reads the continuous emission density.
     *
     * @return particles requested per source update, including a fractional rate
     */
    public synchronized float emissionRate() {
        return emissionRate;
    }

    /**
     * Sets the continuous emission density. Fractional particles carry into later updates.
     *
     * @param particlesPerTick finite, nonnegative particles per update
     * @return this source
     * @throws IllegalArgumentException if the rate is negative or not finite
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource emissionRate(float particlesPerTick) {
        requireOpen();
        emissionRate = requireNonNegative(particlesPerTick, "emissionRate");
        return this;
    }

    /**
     * Selects the factory invoked for each later emission.
     *
     * @param value particle factory
     * @return this source
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource particleType(ParticleType value) {
        requireOpen();
        particleType = Objects.requireNonNull(value, "value");
        return this;
    }

    /**
     * Copies the initial velocity passed to the particle factory.
     *
     * @param value finite initial velocity
     * @return this source
     * @throws IllegalArgumentException if a component is not finite
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource initialVelocity(Vector3f value) {
        requireOpen();
        initialVelocity = finiteCopy(value, "initialVelocity");
        return this;
    }

    /**
     * Selects whether source behavior adds gravity to velocity before applying the operator.
     *
     * @param value true to enable the configured gravity increment
     * @return this source
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource affectedByGravity(boolean value) {
        requireOpen();
        affectedByGravity = value;
        return this;
    }

    /**
     * Copies the per-update velocity increment for gravity-enabled particles.
     *
     * @param value finite gravity vector
     * @return this source
     * @throws IllegalArgumentException if a component is not finite
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource gravity(Vector3f value) {
        requireOpen();
        gravity = finiteCopy(value, "gravity");
        return this;
    }

    /**
     * Copies the initial RGBA color passed to the particle factory.
     *
     * @param value finite RGBA components
     * @return this source
     * @throws IllegalArgumentException if a component is not finite
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource color(Vector4f value) {
        requireOpen();
        color = finiteCopy(value, "color");
        return this;
    }

    /**
     * Applies the same positive scale along all three axes of emitted transforms.
     *
     * @param value finite, positive scale factor
     * @return this source
     * @throws IllegalArgumentException if the scale is nonpositive or not finite
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource size(float value) {
        return size(new Vector3f(value));
    }

    /**
     * Copies the per-axis factors applied after the additional particle rotation.
     *
     * @param value finite, positive X, Y and Z factors
     * @return this source
     * @throws IllegalArgumentException if a component is nonpositive or not finite
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource size(Vector3f value) {
        requireOpen();
        size = positiveCopy(value, "size");
        return this;
    }

    /**
     * Copies the extra rotation applied to the base transform for each emission.
     *
     * @param radians finite Euler angles in radians
     * @return this source
     * @throws IllegalArgumentException if a component is not finite
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource rotation(Vector3f radians) {
        requireOpen();
        rotation = finiteCopy(radians, "rotation");
        return this;
    }

    /**
     * Sets the age at which source behavior removes a particle, before applying gravity or its
     * operator on that update.
     *
     * @param value positive lifetime in group updates
     * @return this source
     * @throws IllegalArgumentException if the lifetime is not positive
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource lifetimeTicks(int value) {
        requireOpen();
        lifetimeTicks = requirePositive(value, "lifetimeTicks");
        return this;
    }

    /**
     * Sets the operator that maps particle state to its next update.
     *
     * @param value non-null particle operator
     * @return this source
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource operator(ParticleOperator value) {
        requireOpen();
        operator = Objects.requireNonNull(value, "value");
        return this;
    }

    /**
     * Selects whether the emitter accumulates its configured continuous rate.
     *
     * @param value true to enable continuous emission
     * @return this source
     * @throws IllegalStateException if this source is closed
     */
    public synchronized ParticleSource active(boolean value) {
        requireOpen();
        active = value;
        return this;
    }

    /**
     * Reports whether continuous emission is enabled and this source is open.
     *
     * @return true while active and open, even if the rate is zero
     */
    public synchronized boolean active() {
        return active && !closed.get();
    }

    /**
     * Counts emission plans, including bursts. Sequence numbers are assigned before particle
     * factories run; this is not a count of live particles.
     *
     * @return the number of plans assigned so far
     */
    public synchronized long emittedCount() {
        return emittedCount;
    }

    /**
     * Reports whether the emitter has been closed.
     *
     * @return true after closure
     */
    public boolean isClosed() {
        return closed.get();
    }

    /**
     * Stops continuous emission and discards fractional carry. Already added particles remain in
     * the group; repeated closure has no further effect.
     */
    @Override
    public synchronized void close() {
        active = false;
        closed.set(true);
        emissionCarry = 0;
    }

    private List<SpawnPlan> plans(int count) {
        List<SpawnPlan> plans = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            Transform particleTransform = transform.copy()
                    .rotate(rotation, false)
                    .scale(size.x, size.y, size.z);
            plans.add(new SpawnPlan(
                    particleTransform,
                    new Vector3f(initialVelocity),
                    new Vector4f(color),
                    emittedCount++,
                    particleType,
                    affectedByGravity,
                    new Vector3f(gravity),
                    lifetimeTicks,
                    operator
            ));
        }
        return plans;
    }

    private ParticleHandle spawn(SpawnPlan plan) {
        Spawn spawn = new Spawn(plan.transform, plan.velocity, plan.color, plan.sequence);
        ParticleInstance instance = Objects.requireNonNull(
                plan.particleType.create(spawn), "particleType result"
        );
        instance.behavior(new SourceBehavior(
                plan.affectedByGravity,
                plan.gravity,
                plan.lifetimeTicks,
                plan.operator
        ));
        return target.add(instance);
    }

    private void requireOpen() {
        if (closed.get()) throw new IllegalStateException("Particle source is closed");
    }

    private record SpawnPlan(
            Transform transform,
            Vector3f velocity,
            Vector4f color,
            long sequence,
            ParticleType particleType,
            boolean affectedByGravity,
            Vector3f gravity,
            int lifetimeTicks,
            ParticleOperator operator
    ) {
    }

    private static final class SourceBehavior implements ParticleBehavior {
        private final boolean affectedByGravity;
        private final Vector3f gravity;
        private final int lifetimeTicks;
        private final ParticleOperator operator;
        private int ageTicks;

        private SourceBehavior(
                boolean affectedByGravity,
                Vector3f gravity,
                int lifetimeTicks,
                ParticleOperator operator
        ) {
            this.affectedByGravity = affectedByGravity;
            this.gravity = gravity;
            this.lifetimeTicks = lifetimeTicks;
            this.operator = operator;
        }

        @Override
        public ParticleUpdate update(
                ParticleSnapshot particle,
                ParticleGroupSnapshot group,
                ClientLevel level
        ) {
            ageTicks++;
            if (ageTicks >= lifetimeTicks) return ParticleUpdate.remove(particle);
            ParticleState state = ParticleState.from(particle, ageTicks, lifetimeTicks);
            if (affectedByGravity) {
                state = state.withVelocity(state.velocity().add(gravity));
            }
            ParticleState result = Objects.requireNonNull(
                    operator.apply(state), "particle operator result"
            );
            return result.toUpdate(particle);
        }
    }

    /** Constructs a particle from the parameters captured for one emission. */
    @FunctionalInterface
    public interface ParticleType {
        /** Builds an instance with the supplied transform, initial velocity and color. */
        ParticleType DEFAULT = spawn -> ParticleInstance.builder(spawn.transform())
                .velocity(spawn.velocity())
                .color(spawn.color())
                .build();

        /**
         * Creates the instance for this emission. Before adding it to the target group, the source
         * installs its own lifetime, gravity and operator behavior on the returned instance.
         *
         * @param spawn captured parameters and sequence for this emission
         * @return the non-null particle to add
         */
        ParticleInstance create(Spawn spawn);
    }

    /**
     * Immutable-by-copy parameters supplied to a custom particle type factory.
     *
     * <p>The default type uses these values directly. A custom type may vary them per emission,
     * for example to add position, velocity, size or color noise.</p>
     */
    public static final class Spawn {
        private final Transform transform;
        private final Vector3f velocity;
        private final Vector4f color;
        private final long sequence;

        private Spawn(Transform transform, Vector3f velocity, Vector4f color, long sequence) {
            this.transform = transform.copy();
            this.velocity = new Vector3f(velocity);
            this.color = new Vector4f(color);
            this.sequence = sequence;
        }

        /**
         * Copies the composed transform for this emission.
         *
         * @return an independent transform
         */
        public Transform transform() {
            return transform.copy();
        }

        /**
         * Copies the captured initial velocity.
         *
         * @return an independent velocity vector
         */
        public Vector3f velocity() {
            return new Vector3f(velocity);
        }

        /**
         * Copies the captured color.
         *
         * @return an independent RGBA vector
         */
        public Vector4f color() {
            return new Vector4f(color);
        }

        /**
         * Identifies this emission in its source’s planning order.
         *
         * @return the zero-based source sequence number
         */
        public long sequence() {
            return sequence;
        }
    }

    /**
     * Initial configuration for a particle source. The transform and vectors are copied on
     * construction and on access; the factory and operator are retained by reference.
     */
    public static final class Settings {
        private final Transform transform;
        private final float emissionRate;
        private final ParticleType particleType;
        private final Vector3f initialVelocity;
        private final boolean affectedByGravity;
        private final Vector3f gravity;
        private final Vector4f color;
        private final Vector3f size;
        private final Vector3f rotation;
        private final int lifetimeTicks;
        private final ParticleOperator operator;
        private final boolean active;

        private Settings(Builder builder) {
            transform = builder.transform.copy();
            emissionRate = builder.emissionRate;
            particleType = builder.particleType;
            initialVelocity = new Vector3f(builder.initialVelocity);
            affectedByGravity = builder.affectedByGravity;
            gravity = new Vector3f(builder.gravity);
            color = new Vector4f(builder.color);
            size = new Vector3f(builder.size);
            rotation = new Vector3f(builder.rotation);
            lifetimeTicks = builder.lifetimeTicks;
            operator = builder.operator;
            active = builder.active;
        }

        /**
         * Starts a builder with an active one-particle-per-update source: identity transform,
         * white color, unit size, zero initial velocity and a 100-update lifetime. Gravity is
         * disabled and the default operator integrates velocity.
         *
         * @return a new settings builder
         */
        public static Builder builder() {
            return new Builder();
        }

        /**
         * Copies the emitter’s base transform.
         *
         * @return an independent transform
         */
        public Transform transform() {
            return transform.copy();
        }

        /**
         * Reads the continuous rate.
         *
         * @return particles per source update
         */
        public float emissionRate() {
            return emissionRate;
        }

        /**
         * Returns the factory used for each emission.
         *
         * @return the configured particle factory
         */
        public ParticleType particleType() {
            return particleType;
        }

        /**
         * Copies the initial particle velocity.
         *
         * @return an independent velocity vector
         */
        public Vector3f initialVelocity() {
            return new Vector3f(initialVelocity);
        }

        /**
         * Reports whether emitted particles receive the configured gravity increment.
         *
         * @return true when gravity is enabled
         */
        public boolean affectedByGravity() {
            return affectedByGravity;
        }

        /**
         * Copies the increment used when gravity is enabled.
         *
         * @return an independent gravity vector
         */
        public Vector3f gravity() {
            return new Vector3f(gravity);
        }

        /**
         * Copies the initial RGBA color.
         *
         * @return an independent color vector
         */
        public Vector4f color() {
            return new Vector4f(color);
        }

        /**
         * Copies the scale factors applied to emitted transforms.
         *
         * @return independent positive X, Y and Z factors
         */
        public Vector3f size() {
            return new Vector3f(size);
        }

        /**
         * Copies the additional particle rotation.
         *
         * @return independent Euler angles in radians
         */
        public Vector3f rotation() {
            return new Vector3f(rotation);
        }

        /**
         * Reads the age at which source behavior removes the particle.
         *
         * @return the positive lifetime in group updates
         */
        public int lifetimeTicks() {
            return lifetimeTicks;
        }

        /**
         * Returns the operator used after optional gravity on each non-expiring update.
         *
         * @return the configured operator
         */
        public ParticleOperator operator() {
            return operator;
        }

        /**
         * Reports whether a source starts with continuous emission enabled.
         *
         * @return the configured activation flag
         */
        public boolean active() {
            return active;
        }
    }

    /**
     * Accumulates initial emitter settings. Transform and vector setters copy their inputs.
     * Building the settings does not create a source or emit particles.
     */
    public static final class Builder {
        private Transform transform = new Transform();
        private float emissionRate = 1;
        private ParticleType particleType = ParticleType.DEFAULT;
        private Vector3f initialVelocity = new Vector3f();
        private boolean affectedByGravity;
        private Vector3f gravity = new Vector3f(0, -0.04f, 0);
        private Vector4f color = new Vector4f(1);
        private Vector3f size = new Vector3f(1);
        private Vector3f rotation = new Vector3f();
        private int lifetimeTicks = 100;
        private ParticleOperator operator = ParticleOperators.integrate();
        private boolean active = true;

        private Builder() {
        }

        /**
         * Copies the base transform used for later emissions.
         *
         * @param value base transform to copy
         * @return this builder
         */
        public Builder transform(Transform value) {
            transform = Objects.requireNonNull(value, "value").copy();
            return this;
        }

        /**
         * Changes the translation of the base transform without replacing its rotation or scale.
         *
         * @param value new position
         * @return this builder
         */
        public Builder position(Vector3f value) {
            transform.setPosition(Objects.requireNonNull(value, "value"));
            return this;
        }

        /**
         * Sets the continuous emission density. Fractional particles carry into later updates.
         *
         * @param particlesPerTick finite, nonnegative particles per update
         * @return this builder
         * @throws IllegalArgumentException if the rate is negative or not finite
         */
        public Builder emissionRate(float particlesPerTick) {
            emissionRate = requireNonNegative(particlesPerTick, "emissionRate");
            return this;
        }

        /**
         * Selects the factory invoked for each later emission.
         *
         * @param value particle factory
         * @return this builder
         */
        public Builder particleType(ParticleType value) {
            particleType = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Copies the initial velocity passed to the particle factory.
         *
         * @param value finite initial velocity
         * @return this builder
         * @throws IllegalArgumentException if a component is not finite
         */
        public Builder initialVelocity(Vector3f value) {
            initialVelocity = finiteCopy(value, "initialVelocity");
            return this;
        }

        /**
         * Selects whether source behavior adds gravity to velocity before applying the operator.
         *
         * @param value true to enable the configured gravity increment
         * @return this builder
         */
        public Builder affectedByGravity(boolean value) {
            affectedByGravity = value;
            return this;
        }

        /**
         * Copies the per-update velocity increment for gravity-enabled particles.
         *
         * @param value finite gravity vector
         * @return this builder
         * @throws IllegalArgumentException if a component is not finite
         */
        public Builder gravity(Vector3f value) {
            gravity = finiteCopy(value, "gravity");
            return this;
        }

        /**
         * Copies the initial RGBA color passed to the particle factory.
         *
         * @param value finite RGBA components
         * @return this builder
         * @throws IllegalArgumentException if a component is not finite
         */
        public Builder color(Vector4f value) {
            color = finiteCopy(value, "color");
            return this;
        }

        /**
         * Applies the same positive scale along all three axes of emitted transforms.
         *
         * @param value finite, positive scale factor
         * @return this builder
         * @throws IllegalArgumentException if the scale is nonpositive or not finite
         */
        public Builder size(float value) {
            return size(new Vector3f(value));
        }

        /**
         * Copies the per-axis factors applied after the additional particle rotation.
         *
         * @param value finite, positive X, Y and Z factors
         * @return this builder
         * @throws IllegalArgumentException if a component is nonpositive or not finite
         */
        public Builder size(Vector3f value) {
            size = positiveCopy(value, "size");
            return this;
        }

        /**
         * Copies the extra rotation applied to the base transform for each emission.
         *
         * @param radians finite Euler angles in radians
         * @return this builder
         * @throws IllegalArgumentException if a component is not finite
         */
        public Builder rotation(Vector3f radians) {
            rotation = finiteCopy(radians, "rotation");
            return this;
        }

        /**
         * Sets the age at which source behavior removes a particle, before applying gravity or its
         * operator on that update.
         *
         * @param value positive lifetime in group updates
         * @return this builder
         * @throws IllegalArgumentException if the lifetime is not positive
         */
        public Builder lifetimeTicks(int value) {
            lifetimeTicks = requirePositive(value, "lifetimeTicks");
            return this;
        }

        /**
         * Sets the operator that maps particle state to its next update.
         *
         * @param value non-null particle operator
         * @return this builder
         */
        public Builder operator(ParticleOperator value) {
            operator = Objects.requireNonNull(value, "value");
            return this;
        }

        /**
         * Selects whether the emitter accumulates its configured continuous rate.
         *
         * @param value true to enable continuous emission
         * @return this builder
         */
        public Builder active(boolean value) {
            active = value;
            return this;
        }

        /**
         * Snapshots this configuration. Later builder changes do not replace the captured values.
         *
         * @return new source settings
         */
        public Settings build() {
            return new Settings(this);
        }
    }

    private static float requireNonNegative(float value, String name) {
        if (!Float.isFinite(value) || value < 0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative");
        }
        return value;
    }

    private static int requirePositive(int value, String name) {
        if (value <= 0) throw new IllegalArgumentException(name + " must be positive");
        return value;
    }

    private static Vector3f finiteCopy(Vector3f value, String name) {
        Vector3f result = new Vector3f(Objects.requireNonNull(value, name));
        if (!result.isFinite()) {
            throw new IllegalArgumentException(name + " must contain only finite values");
        }
        return result;
    }

    private static Vector4f finiteCopy(Vector4f value, String name) {
        Vector4f result = new Vector4f(Objects.requireNonNull(value, name));
        if (!result.isFinite()) {
            throw new IllegalArgumentException(name + " must contain only finite values");
        }
        return result;
    }

    private static Vector3f positiveCopy(Vector3f value, String name) {
        Vector3f result = finiteCopy(value, name);
        if (result.x <= 0 || result.y <= 0 || result.z <= 0) {
            throw new IllegalArgumentException(name + " components must be positive");
        }
        return result;
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic;

import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Connects one animation source to the internal pose slot of a {@link ModelInstance}.
 *
 * <p>Use {@link #install(ModelInstance, PoseDriver)} to forward game ticks and render samples to
 * the source. When an instance retires, the host can {@linkplain #detach(ModelInstance) detach}
 * the binding so that reload can move it to a replacement. Use {@link #close()} to end the binding and
 * manage the wrapped source's lifetime separately.
 */
public final class ModelPoseBinding implements RebindablePoseDriver, AutoCloseable {

    private final PoseDriver source;
    private volatile ModelInstance model;
    private volatile boolean closed;

    private ModelPoseBinding(ModelInstance model, PoseDriver source) {
        this.model = Objects.requireNonNull(model, "model");
        this.source = Objects.requireNonNull(source, "source");
    }

    /**
     * Installs a binding for an animation source on {@code model}.
     *
     * <p>If the slot already holds a binding for this same source object, returns that binding.
     * A different binding currently in the slot is closed before the new one is installed.
     * Configure any pose destination held by the source before calling this method.
     *
     * @param model non-null instance receiving the binding
     * @param source non-null animation source to forward ticks and samples to
     * @return the binding installed on {@code model}
     */
    public static synchronized ModelPoseBinding install(ModelInstance model, PoseDriver source) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(source, "source");
        ModelPoseBinding current = installedFor(model, source);
        if (current != null) {
            current.install();
            return current;
        }
        if (model.getPoseDriver() instanceof ModelPoseBinding previous) {
            previous.close();
        }
        ModelPoseBinding binding = new ModelPoseBinding(model, source);
        binding.install();
        return binding;
    }

    /**
     * Looks up the binding in the model's current pose slot by source identity.
     *
     * @param model non-null instance whose pose slot to check
     * @param source source object to match by identity
     * @return the installed binding for that source, or {@code null} if the slot has no match
     */
    public static @Nullable ModelPoseBinding installedFor(ModelInstance model, PoseDriver source) {
        if (model.getPoseDriver() instanceof ModelPoseBinding binding && binding.source == source) {
            return binding;
        }
        return null;
    }

    /**
     * Returns the original animation source.
     *
     * @return the same source object throughout the binding's lifetime, including after close
     */
    public PoseDriver source() {
        return source;
    }

    /**
     * Returns the associated model instance, even if its pose slot has been cleared separately.
     *
     * @return the associated instance, or {@code null} while detached or after close
     */
    public @Nullable ModelInstance model() {
        return model;
    }

    /**
     * Reports whether this binding has been closed.
     *
     * @return {@code true} after terminal close; a detached binding remains open
     */
    public boolean isClosed() {
        return closed;
    }

    /**
     * Forwards a game tick once to the source while this binding is open.
     *
     * @param deltaSeconds elapsed game-tick time in seconds, passed unchanged to the source
     */
    @Override
    public void tick(float deltaSeconds) {
        if (!closed) {
            source.tick(deltaSeconds);
        }
    }

    /**
     * Forwards a render sample once to the source while this binding is open.
     *
     * @param partialTick finite game-tick fraction, passed unchanged to the source
     * @throws IllegalArgumentException if the binding is open and {@code partialTick} is not finite
     */
    @Override
    public void sample(float partialTick) {
        if (closed) {
            return;
        }
        if (!Float.isFinite(partialTick)) {
            throw new IllegalArgumentException("partialTick must be finite");
        }
        source.sample(partialTick);
    }

    /**
     * Moves this binding and its rebindable source to the replacement model instance.
     *
     * <p>The source retargets first. After that call succeeds, the binding clears the previous
     * slot if it still owns it and installs on the replacement. With the same associated
     * instance, this restores the slot without asking the source to retarget.
     *
     * @param fresh non-null replacement instance that receives the binding and future pose writes
     * @throws IllegalStateException if this binding is closed or its source does not support rebinding
     */
    @Override
    public synchronized void rebind(ModelInstance fresh) {
        Objects.requireNonNull(fresh, "fresh");
        if (closed) {
            throw new IllegalStateException("model pose binding is closed");
        }
        if (!(source instanceof RebindablePoseDriver)) {
            throw new IllegalStateException("pose driver does not support rebind: "
                    + source.getClass().getName());
        }
        ModelInstance previous = model;
        if (previous == fresh) {
            install();
            return;
        }
        ((RebindablePoseDriver) source).rebind(fresh);
        if (previous != null && previous.getPoseDriver() == this) {
            previous.setPoseDriver(null);
        }
        model = fresh;
        install();
    }

    /**
     * Reinstalls this binding in its associated model's pose slot.
     *
     * <p>If a different binding is installed, closes it first. Use
     * {@link #rebind(ModelInstance)} to assign an instance after a detach.
     *
     * @throws IllegalStateException if this binding is closed or has no associated model instance
     */
    public synchronized void install() {
        if (closed) {
            throw new IllegalStateException("model pose binding is closed");
        }
        ModelInstance current = model;
        if (current == null) {
            throw new IllegalStateException("model pose binding has no instance");
        }
        if (current.getPoseDriver() instanceof ModelPoseBinding previous && previous != this) {
            previous.close();
        }
        if (current.getPoseDriver() != this) {
            current.setPoseDriver(this);
        }
    }

    /**
     * Clears this binding's association with {@code instance} and releases its pose slot if
     * this binding still owns it.
     *
     * <p>Use this when retiring an instance for reload; an open binding with a rebindable source
     * can later move to a replacement. Calls for other instances or after close have no effect.
     *
     * @param instance non-null instance being retired
     */
    public synchronized void detach(ModelInstance instance) {
        ModelInstance current = model;
        if (closed || current != instance) {
            return;
        }
        model = null;
        if (instance.getPoseDriver() == this) {
            instance.setPoseDriver(null);
        }
    }

    /**
     * Permanently closes this binding and clears its model's pose slot if it still owns it.
     *
     * <p>Repeated calls have no effect. The wrapped source stays caller-owned; its lifecycle
     * is independent of the binding.
     */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        ModelInstance current = model;
        model = null;
        if (current != null && current.getPoseDriver() == this) {
            current.setPoseDriver(null);
        }
    }
}

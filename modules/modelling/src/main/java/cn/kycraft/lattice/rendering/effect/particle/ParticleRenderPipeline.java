package cn.kycraft.lattice.rendering.effect.particle;

import cn.kycraft.lattice.rendering.effect.DuplicatePolicy;
import cn.kycraft.lattice.rendering.effect.PipelineRegistration;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineContext;
import cn.kycraft.lattice.rendering.effect.WorldRenderPipelineRegistry;
import cn.kycraft.lattice.rendering.effect.pipeline.CompiledRenderPipeline;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns a world render pass, its particle group, optional emitters and a batch renderer. The client updates sources and then the group; rendering packs visible transforms for the current camera filter into one reusable instance buffer.
 */
public final class ParticleRenderPipeline implements PipelineRegistration {
    private final ResourceLocation owner;
    private final RenderPipelineDescriptor descriptor;
    private final ParticleBatchRenderer renderer;
    private final ParticleGroup group = new ParticleGroup();
    private final ParticleInstanceBuffer instances = new ParticleInstanceBuffer(256);
    private final ParticleInstanceBuffer depthSortedInstances = new ParticleInstanceBuffer(256);
    private final ParticleDepthSorter depthSorter = new ParticleDepthSorter();
    private final CopyOnWriteArrayList<ParticleSource> sources = new CopyOnWriteArrayList<>();
    private final PipelineRegistration registration;
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile int lastVisibleCount;
    private volatile long lastRenderNanos;
    private volatile boolean sortBackToFront;

    private ParticleRenderPipeline(ResourceLocation owner, RenderPipelineDescriptor descriptor,
                                   DuplicatePolicy duplicatePolicy, ParticleBatchRenderer renderer) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.descriptor = Objects.requireNonNull(descriptor, "descriptor");
        this.renderer = Objects.requireNonNull(renderer, "renderer");
        registration = WorldRenderPipelineRegistry.register(
                owner, descriptor, duplicatePolicy, this::render
        );
        try {
            ClientParticleRuntime.add(this, duplicatePolicy);
        } catch (RuntimeException exception) {
            registration.close();
            renderer.close();
            throw exception;
        }
    }

    /**
     * Registers a particle pass and enrolls its group in client updates. Close the handle with the owner, or use {@link cn.kycraft.lattice.rendering.effect.RenderPipelineScope#particles} to delegate ownership.
     *
     * @param owner identifier of the caller
     * @param descriptor world stage, ID and draw configuration
     * @param duplicatePolicy how to handle an existing pipeline ID
     * @param renderer batch renderer owned and closed by this pipeline after successful registration
     * @return the registered particle pipeline
     * @throws IllegalStateException if the duplicate policy rejects the ID
     */
    public static ParticleRenderPipeline register(
            ResourceLocation owner,
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            ParticleBatchRenderer renderer
    ) {
        return new ParticleRenderPipeline(owner, descriptor, duplicatePolicy, renderer);
    }

    /**
     * Adds an existing instance to the group and returns a handle for that membership.
     *
     * @param instance particle instance to add
     * @return handle for the newly added entry
     * @throws IllegalStateException if the pipeline is closed
     * @throws NullPointerException if the instance is null
     */
    public ParticleHandle add(ParticleInstance instance) {
        requireOpen();
        return group.add(instance);
    }

    /**
     * Builds a default particle instance using the supplied transform and adds it to this group.
     *
     * @param transform initial particle transform
     * @return handle for the new instance
     * @throws IllegalStateException if the pipeline is closed
     */
    public ParticleHandle create(Transform transform) {
        return add(ParticleInstance.builder(transform).build());
    }

    /**
     * Creates an emitter targeting this pipeline's group. The pipeline tracks it for automatic updates and cleanup.
     *
     * @param settings initial emitter configuration
     * @return the new managed source
     * @throws IllegalStateException if the pipeline is closed
     */
    public ParticleSource source(ParticleSource.Settings settings) {
        requireOpen();
        ParticleSource source = new ParticleSource(group, settings);
        sources.add(source);
        return source;
    }

    /**
     * Returns a snapshot of the tracked source handles in insertion order.
     *
     * @return unmodifiable source list; the source objects themselves remain live
     */
    public List<ParticleSource> sources() {
        return List.copyOf(sources);
    }

    /**
     * Removes and closes a tracked emitter, which stops future emission. Particles already added remain in the group.
     *
     * @param source emitter to remove
     * @return true if this pipeline tracked and removed it
     * @throws NullPointerException if the source is null
     */
    public boolean removeSource(ParticleSource source) {
        Objects.requireNonNull(source, "source");
        if (!sources.remove(source)) return false;
        source.close();
        return true;
    }

    /**
     * Closes the tracked emitters and clears their registrations. Use {@link #clear()} to clear particles already in the group.
     */
    public void clearSources() {
        sources.forEach(ParticleSource::close);
        sources.clear();
    }

    /**
     * Returns the group that this pipeline updates and renders.
     *
     * @return the live particle group, not a snapshot
     */
    public ParticleGroup group() {
        return group;
    }

    /**
     * Installs the object-level update callback for the group.
     *
     * @param controller non-null callback for group snapshots and updates
     * @throws IllegalStateException if the pipeline is closed
     */
    public void controller(ParticleGroupBehavior controller) {
        requireOpen();
        group.controller(controller);
    }

    /**
     * Installs the packed-buffer update callback. The group applies its output before object-level group and instance behaviors for the same update.
     *
     * @param controller non-null callback for the current and output buffers
     * @throws IllegalStateException if the pipeline is closed
     */
    public void bufferController(ParticleBufferGroupBehavior controller) {
        requireOpen();
        group.bufferController(controller);
    }

    /**
     * Sets whether the CPU sorts visible packed instances farthest-first before passing them to the batch renderer. Sorting is initially disabled.
     *
     * @param value true to sort by distance to the render camera
     * @throws IllegalStateException if the pipeline is closed
     */
    public void sortBackToFront(boolean value) {
        requireOpen();
        sortBackToFront = value;
    }

    /**
     * Reports the requested instance ordering.
     *
     * @return whether the CPU sorts visible instances farthest-first
     */
    public boolean sortsBackToFront() {
        return sortBackToFront;
    }

    /**
     * Returns the current number of entries in the group, independently of the camera filter.
     *
     * @return particle count
     */
    public int activeCount() {
        return group.size();
    }

    /**
     * Reads the number of instances packed after applying the current camera’s particle filter in the most recent traversal.
     *
     * @return visible instance count
     */
    public int lastVisibleCount() {
        return lastVisibleCount;
    }

    /**
     * Reads the most recent CPU time for optional sorting and the batch-render callback, starting after visibility packing. An empty packed buffer records zero.
     *
     * @return elapsed time in nanoseconds
     */
    public long lastRenderNanos() {
        return lastRenderNanos;
    }

    /**
     * Removes the group’s current particles and invalidates their handles. Tracked emitters remain available for later updates.
     */
    public void clear() {
        group.clear();
    }

    void clearWorldState() {
        clearSources();
        group.clear();
    }

    void update(ClientLevel level) {
        if (closed.get()) return;
        sources.removeIf(ParticleSource::isClosed);
        sources.forEach(source -> source.update(level));
        group.update(level);
    }

    private void render(WorldRenderPipelineContext context) {
        if (closed.get()) return;
        instances.beginWrite();
        group.writeVisible(instances, CameraRenderContext.currentFilter().particles());
        lastVisibleCount = instances.size();
        if (instances.isEmpty()) {
            lastRenderNanos = 0;
            return;
        }
        long started = System.nanoTime();
        try {
            ParticleInstanceBuffer renderInstances = instances;
            if (sortBackToFront && instances.size() > 1) {
                Vec3 camera = context.camera().getPosition();
                renderInstances = depthSorter.sortedInstances(instances, depthSortedInstances,
                        (float) camera.x, (float) camera.y, (float) camera.z);
            }
            renderer.render(renderInstances, context);
        } finally {
            lastRenderNanos = System.nanoTime() - started;
        }
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("Particle pipeline is closed: " + id());
        }
    }

    /**
     * Returns the ID of this pipeline’s descriptor.
     *
     * @return world pass identifier
     */
    @Override
    public ResourceLocation id() {
        return descriptor.id();
    }

    /**
     * Returns the owner supplied at registration.
     *
     * @return registering owner ID
     */
    @Override
    public ResourceLocation owner() {
        return owner;
    }

    /**
     * Checks this handle and its underlying world registration.
     *
     * @return true while this pipeline is open and its world registration is active
     */
    @Override
    public boolean isActive() {
        return !closed.get() && registration.isActive();
    }

    /**
     * Returns the configuration for this particle pass.
     *
     * @return registered descriptor
     */
    @Override
    public RenderPipelineDescriptor descriptor() {
        return descriptor;
    }

    /**
     * Returns the compiled pipeline of the world registration.
     *
     * @return compiled draw configuration
     */
    @Override
    public CompiledRenderPipeline compiledPipeline() {
        return registration.compiledPipeline();
    }

    /**
     * Unregisters the pass and client updates, closes its emitters, clears its particle group, and closes the batch renderer. Repeated calls have no further effect.
     */
    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) return;
        ClientParticleRuntime.remove(this);
        registration.close();
        clearSources();
        group.clear();
        renderer.close();
    }
}

package cn.kycraft.lattice.rendering.effect;

import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import cn.kycraft.lattice.rendering.effect.particle.ParticleBatchRenderer;
import cn.kycraft.lattice.rendering.effect.particle.ParticleRenderPipeline;
import cn.kycraft.lattice.rendering.effect.post.PostProcessPass;
import cn.kycraft.lattice.rendering.effect.post.PostProcessPipelineRegistry;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraph;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphRegistration;
import cn.kycraft.lattice.rendering.effect.post.graph.PostProcessGraphRegistry;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderDescriptor;
import cn.kycraft.lattice.rendering.effect.shader.RenderShaderRegistry;
import cn.kycraft.lattice.rendering.effect.shader.ShaderLoadListener;
import cn.kycraft.lattice.rendering.effect.shader.ShaderRegistration;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Owns related client render registrations under one identifier. Retained handles and child scopes close in reverse order of their first attachment.
 */
public final class RenderPipelineScope implements RenderPipelineRegistrar, AutoCloseable {
    private final ResourceLocation owner;
    private final Deque<AutoCloseable> registrations = new ArrayDeque<>();
    private boolean closed;

    /**
     * Creates an empty scope for the supplied owner.
     *
     * @param owner identifier used for subsequent registrations
     * @return new open scope
     * @throws NullPointerException if the owner is null
     */
    public static RenderPipelineScope create(ResourceLocation owner) {
        return new RenderPipelineScope(owner);
    }

    private RenderPipelineScope(ResourceLocation owner) {
        this.owner = Objects.requireNonNull(owner, "owner");
    }

    /**
     * Returns the identifier used when this scope registers a pipeline or shader.
     *
     * @return owner ID
     */
    @Override
    public ResourceLocation owner() {
        return owner;
    }

    /**
     * Creates and retains a scope with its own owner ID. Closing the parent also closes the child and its owned registrations.
     *
     * @param childOwner identifier for registrations created through the child
     * @return owned child scope
     * @throws IllegalStateException if the parent is already closed
     */
    public RenderPipelineScope child(ResourceLocation childOwner) {
        return own(create(childOwner));
    }

    /**
     * Retains a closeable once by object identity and returns the same reference. If the scope has closed, it first attempts to close the incoming handle, then reports the closed scope.
     *
     * @param <T> handle type
     * @param registration handle whose close is delegated to this scope
     * @return the supplied handle
     * @throws NullPointerException if the registration is null
     * @throws IllegalStateException if this scope has already closed
     */
    public synchronized <T extends AutoCloseable> T own(T registration) {
        Objects.requireNonNull(registration, "registration");
        if (closed) {
            IllegalStateException failure = new IllegalStateException("Render pipeline scope is closed: " + owner);
            try {
                registration.close();
            } catch (Exception exception) {
                failure.addSuppressed(exception);
            }
            throw failure;
        }
        if (registrations.stream().noneMatch(existing -> existing == registration)) {
            registrations.addFirst(registration);
        }
        return registration;
    }

    /**
     * Registers a shader with this owner and retains its registration.
     *
     * @param descriptor shader definition
     * @param duplicatePolicy behavior when the shader ID is already registered
     * @param listener callback passed to shader registration
     * @return owned shader registration
     */
    @Override
    public ShaderRegistration shader(
            RenderShaderDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            ShaderLoadListener listener
    ) {
        return own(RenderShaderRegistry.register(owner, descriptor, duplicatePolicy, listener));
    }

    /**
     * Registers a world-stage callback with this owner and retains its handle.
     *
     * @param descriptor world stage, pipeline ID and draw configuration
     * @param duplicatePolicy behavior for an existing ID
     * @param pipeline callback for participating world passes
     * @return owned world registration
     */
    @Override
    public PipelineRegistration world(
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            WorldRenderPipeline pipeline
    ) {
        return own(WorldRenderPipelineRegistry.register(owner, descriptor, duplicatePolicy, pipeline));
    }

    /**
     * Registers and owns a standalone post-processing pass.
     *
     * @param descriptor pipeline ID and post-processing placement
     * @param duplicatePolicy behavior for an existing ID
     * @param pass post-processing callback
     * @return owned pass registration
     */
    @Override
    public PipelineRegistration postProcess(
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            PostProcessPass pass
    ) {
        return own(PostProcessPipelineRegistry.register(owner, descriptor, duplicatePolicy, pass));
    }

    /**
     * Registers and owns a post-processing graph.
     *
     * @param descriptor graph registration ID, placement and priority
     * @param duplicatePolicy behavior for an existing ID
     * @param graph graph of post-processing stages
     * @return owned graph registration
     */
    @Override
    public PostProcessGraphRegistration graph(
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            PostProcessGraph graph
    ) {
        return own(PostProcessGraphRegistry.register(owner, descriptor, duplicatePolicy, graph));
    }

    /**
     * Registers a managed effect pipeline under this owner. Spawn individual instances through the returned handle.
     *
     * @param <T> rendered effect type
     * @param descriptor pipeline ID and world placement
     * @param duplicatePolicy behavior for an existing ID
     * @param sortBackToFront whether to draw visible instances farthest-first
     * @param renderer shared instance renderer
     * @return owned effect pipeline
     */
    @Override
    public <T extends RenderEffect> EffectRenderPipeline<T> effects(
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            boolean sortBackToFront,
            EffectRenderer<T> renderer
    ) {
        return own(EffectRenderPipeline.register(
                owner, descriptor, duplicatePolicy, sortBackToFront, renderer
        ));
    }

    /**
     * Registers a particle group and its batch renderer under this owner. Add instances or create emitters through the returned handle.
     *
     * @param descriptor pipeline ID and world placement
     * @param duplicatePolicy behavior for an existing ID
     * @param renderer renderer for packed visible instances
     * @return owned particle pipeline
     */
    @Override
    public ParticleRenderPipeline particles(
            RenderPipelineDescriptor descriptor,
            DuplicatePolicy duplicatePolicy,
            ParticleBatchRenderer renderer
    ) {
        return own(ParticleRenderPipeline.register(owner, descriptor, duplicatePolicy, renderer));
    }

    /**
     * Reports whether this scope has begun closing.
     *
     * @return true once closure has started
     */
    public synchronized boolean isClosed() {
        return closed;
    }

    /**
     * Counts the handles still retained for scope cleanup. An independently closed handle remains counted while the scope still retains it.
     *
     * @return number of distinct retained handles
     */
    public synchronized int registrationCount() {
        return registrations.size();
    }

    /**
     * Closes retained handles in reverse order of attachment and empties the scope. A close exception from one handle is recorded while the remaining handles are still processed.
     *
     * @throws IllegalStateException if a handle throws during close; the first exception is the cause and later exceptions are suppressed
     */
    @Override
    public void close() {
        RuntimeException failure = null;
        while (true) {
            AutoCloseable registration;
            synchronized (this) {
                if (!closed) closed = true;
                registration = registrations.pollFirst();
            }
            if (registration == null) break;
            try {
                registration.close();
            } catch (Exception exception) {
                if (failure == null) {
                    failure = new IllegalStateException("Failed to close render pipeline scope " + owner, exception);
                } else {
                    failure.addSuppressed(exception);
                }
            }
        }
        if (failure != null) throw failure;
    }
}

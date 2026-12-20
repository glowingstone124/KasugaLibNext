package cn.kycraft.lattice.rendering.models.uml.backend;

import cn.kycraft.lattice.rendering.models.uml.bridge.Bridge;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.framework.render.RenderContext;
import cn.kycraft.lattice.rendering.models.uml.framework.render.RenderableFactory;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Owns the cached render resource for one mount on its backend's render
 * thread. The backend controls pose updates and frame submission.
 *
 * @param <BridgeType> bridge type for the mounted model
 * @param <BackendRenderableType> cached resource type
 * @param <BackendContextType> backend draw input type
 * @param <BackendTransformType> host transform or draw metadata type
 */
public abstract class BackendContext<
        BridgeType extends Bridge<BackendRenderableType>,
        BackendRenderableType,
        BackendContextType,
        BackendTransformType>
        implements RenderContext<BackendRenderableType, BackendContextType, BackendTransformType> {
    /**
     * @return the bridge associated with this mount
     */
    @Getter
    private final BridgeType bridge;
    @Getter
    private final ModelInstance modelInstance;
    private final RenderableFactory<? extends BackendRenderableType> factory;
    private BackendRenderableType cache;
    @Getter
    @Setter
    private boolean render = true;
    @Getter
    private boolean closed;

    /**
     * Creates a mount context using the bridge as its resource factory.
     * The resource is allocated on the first call to {@link #apply()}.
     *
     * @param bridge the model bridge and resource factory
     * @param modelInstance the instance associated with the mount
     * @throws NullPointerException if either argument is null
     */
    public BackendContext(BridgeType bridge, ModelInstance modelInstance) {
        this(bridge, modelInstance, bridge);
    }

    /**
     * Creates a mount context with a backend-supplied resource factory.
     * The mount starts enabled; resource allocation is deferred to {@link #apply()}.
     *
     * @param bridge the model bridge
     * @param modelInstance the instance associated with the mount
     * @param factory the factory supplying the cached render resource
     * @throws NullPointerException if any argument is null
     */
    public BackendContext(BridgeType bridge, ModelInstance modelInstance,
                          RenderableFactory<? extends BackendRenderableType> factory) {
        this.bridge = Objects.requireNonNull(bridge, "bridge");
        this.modelInstance = Objects.requireNonNull(modelInstance, "modelInstance");
        this.factory = Objects.requireNonNull(factory, "factory");
    }

    /**
     * Inspects the cached resource without invoking the factory.
     *
     * @return the allocated resource, or {@code null} before successful
     * allocation or after closure
     */
    public final @Nullable BackendRenderableType peekRenderable() {
        return cache;
    }

    /**
     * {@inheritDoc}
     *
     * @throws NullPointerException if the factory returns null; the cache
     * remains empty and a later call may retry allocation
     */
    @Override
    public BackendRenderableType apply() {
        if (closed) throw new IllegalStateException("Render context is closed");
        if (cache == null) cache = Objects.requireNonNull(factory.createRenderable(modelInstance), "renderable");
        return cache;
    }

    @Override
    public abstract BackendTransformType beforeRender(BackendContextType context);

    /**
     * Retires this context, clears the cached reference, and closes the
     * resource when it implements {@link AutoCloseable}. The mount is
     * already closed when resource cleanup runs; subsequent calls are no-ops.
     *
     * @throws Exception if cleanup of the cached resource fails
     */
    @Override
    public void close() throws Exception {
        if (closed) return;
        closed = true;
        BackendRenderableType retired = cache;
        cache = null;
        if (retired instanceof AutoCloseable closeable) closeable.close();
    }
}

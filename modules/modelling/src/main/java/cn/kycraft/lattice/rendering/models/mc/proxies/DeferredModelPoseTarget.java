package cn.kycraft.lattice.rendering.models.mc.proxies;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.output.PoseOutput;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.AnimationTarget;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.AnimationTargetRef;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.RenderSampleContext;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.TargetPublication;
import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.target.ModelPoseTarget;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Pose target that can exist before the model resource is published. It preserves the latest
 * logical publication and hands it to the first successfully bound model.
 */
public final class DeferredModelPoseTarget implements AnimationTarget<PoseOutput> {

    /** Creates an unbound deferred model pose target. */
    public DeferredModelPoseTarget() {
    }

    @Nullable
    private ModelPoseTarget delegate;
    @Nullable
    private TargetPublication<PoseOutput> latest;
    private boolean closed;

    /**
     * Identifies the slot used by this target and its eventual model binding.
     *
     * @return the model-pose target reference
     */
    @Override
    public AnimationTargetRef ref() {
        return AnimationTargetRef.modelPose();
    }

    /**
     * Binds this target to a model and republishes the latest pose if present.
     *
     * @param model model receiving future pose publications
     */
    public synchronized void rebind(ModelInstance model) {
        Objects.requireNonNull(model, "model");
        if (closed) {
            throw new IllegalStateException("deferred model pose target is closed");
        }
        if (delegate == null) {
            delegate = new ModelPoseTarget(model);
        } else {
            delegate.rebind(model);
        }
        if (latest != null) {
            delegate.publish(latest);
        }
    }

    /**
     * Remembers the latest completed pose publication and forwards it immediately if a model is
     * bound. Before the first bind, slot validation is deferred until delivery to the model
     * endpoint. The retained value is set before forwarding: a valid later publication replaces
     * one that the endpoint rejected. Publishing does not itself sample a pose.
     *
     * @param publication committed state addressed to the model-pose slot
     * @throws NullPointerException if the publication is null
     * @throws IllegalStateException if the target is closed
     * @throws IllegalArgumentException if a bound endpoint receives a publication for another slot
     */
    @Override
    public synchronized void publish(TargetPublication<PoseOutput> publication) {
        Objects.requireNonNull(publication, "publication");
        if (closed) {
            throw new IllegalStateException("deferred model pose target is closed");
        }
        latest = publication;
        if (delegate != null) {
            delegate.publish(publication);
        }
    }

    /**
     * Samples the bound endpoint's latest publication. A target with no bound model, or one
     * already closed, leaves the model untouched.
     *
     * @param context render frame token and interpolation fraction
     */
    @Override
    public synchronized void sample(RenderSampleContext context) {
        if (!closed && delegate != null) {
            delegate.sample(context);
        }
    }

    /**
     * Samples the supplied publication batch rather than selecting a newer stored revision.
     * Like the single-argument overload, it does nothing until binding or after closure.
     *
     * @param publication model-pose publication selected for this render
     * @param context render frame token and interpolation fraction
     */
    @Override
    public synchronized void sample(TargetPublication<PoseOutput> publication,
                                    RenderSampleContext context) {
        if (!closed && delegate != null) {
            delegate.sample(publication, context);
        }
    }

    /**
     * Discards the retained publication and closes the bound endpoint, if present. The endpoint
     * clears its pose without closing the model instance. Repeated calls do nothing.
     */
    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        latest = null;
        if (delegate != null) {
            delegate.close();
            delegate = null;
        }
    }
}

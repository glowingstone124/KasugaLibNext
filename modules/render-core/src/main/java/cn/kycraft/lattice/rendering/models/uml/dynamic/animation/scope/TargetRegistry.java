package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Registers animation target endpoints and exposes their latest completed render batch.
 *
 * <p>Each logical publication visits bindings in registration order. The registry presents one
 * completed batch to render sampling and owns the close lifecycle of its registered endpoints.
 */
public final class TargetRegistry implements AnimationRenderPort, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(TargetRegistry.class);

    private final Object lock = new Object();
    private final Map<AnimationTargetRef, TargetBinding<?>> bindings = new LinkedHashMap<>();
    private volatile RenderBatch latestBatch = RenderBatch.empty();
    private volatile RenderFrameToken lastSampledFrame;
    private boolean closed;

    /**
     * Adds an endpoint, its output evaluator, and its publication history in registration order.
     *
     * <p>The endpoint joins the render batch when its first publication succeeds.
     *
     * @param binding binding with a stable, non-null target reference
     * @throws IllegalArgumentException if the reference is already registered
     * @throws IllegalStateException if the registry is closed
     */
    public void register(TargetBinding<?> binding) {
        Objects.requireNonNull(binding, "binding");
        AnimationTargetRef ref = Objects.requireNonNull(binding.ref(), "target ref");
        synchronized (lock) {
            requireOpen();
            if (bindings.containsKey(ref)) {
                throw new IllegalArgumentException("target already registered: " + ref);
            }
            bindings.put(ref, binding);
        }
    }

    /**
     * Evaluates and publishes the supplied logical revision in registration order.
     *
     * <p>Each binding's output history advances after its endpoint accepts the publication.
     * If evaluation or publication throws a {@link RuntimeException}, the completed batch
     * carries that binding's last accepted publication when one exists. A binding without
     * an accepted publication joins a later batch on success; other bindings continue.
     *
     * @param context frozen logical inputs for this publication pass
     * @throws IllegalStateException if the registry is closed
     */
    public void publish(TargetEvaluationContext context) {
        Objects.requireNonNull(context, "context");
        synchronized (lock) {
            requireOpen();
            List<RenderEntry<?>> rendered = new ArrayList<>(bindings.size());
            for (Map.Entry<AnimationTargetRef, TargetBinding<?>> entry : bindings.entrySet()) {
                try {
                    rendered.add(evaluateAndPublish(entry.getValue(), entry.getKey(), context));
                } catch (RuntimeException failure) {
                    LOG.error(
                            "Target {} failed while publishing revision {}",
                            entry.getKey(),
                            context.revision(),
                            failure);
                    RenderEntry<?> previous = previousEntry(entry.getKey());
                    if (previous != null) {
                        rendered.add(previous);
                    }
                }
            }
            latestBatch = new RenderBatch(context.revision(), List.copyOf(rendered));
        }
    }

    /**
     * Samples one captured, completed batch in registration order.
     *
     * <p>A concurrent publication may finish during sampling; this call still uses its captured
     * batch. Entries carried forward after a target failure retain their own earlier revision.
     * If an endpoint throws a {@link RuntimeException} while sampling, the remaining entries
     * are still sampled.
     *
     * <p>A frame token equal to the last sampled token skips the call, even if another batch
     * has since been published. Use a new token for the next render frame.
     *
     * @param context frame token, interpolation fraction and frame-only inputs
     */
    @Override
    public synchronized void sample(RenderSampleContext context) {
        Objects.requireNonNull(context, "context");
        if (context.frameToken().equals(lastSampledFrame)) {
            return;
        }
        lastSampledFrame = context.frameToken();
        RenderBatch batch = latestBatch;
        for (RenderEntry<?> entry : batch.entries()) {
            try {
                sampleEntry(entry, context);
            } catch (RuntimeException failure) {
                LOG.error(
                        "Target {} failed while sampling revision {}",
                        entry.publication().ref(),
                        batch.revision(),
                        failure);
            }
        }
    }

    /**
     * Returns a snapshot of registered endpoints in registration order, including endpoints
     * awaiting their first publication.
     *
     * @return unmodifiable list of the registered endpoint references, empty after closing
     */
    public List<AnimationTarget<?>> renderTargets() {
        synchronized (lock) {
            List<AnimationTarget<?>> targets = new ArrayList<>(bindings.size());
            for (TargetBinding<?> binding : bindings.values()) {
                targets.add(binding.target());
            }
            return List.copyOf(targets);
        }
    }

    /**
     * Closes registered endpoints in order and empties both registrations and the render batch.
     *
     * <p>Every endpoint is given a chance to close when an endpoint throws a
     * {@link RuntimeException}. Repeated calls leave the registry closed. A render call that
     * already captured a batch uses that batch for the rest of the call.
     *
     * @throws IllegalStateException if endpoint closure fails, with the first failure as its
     *                               cause and later failures suppressed
     */
    @Override
    public void close() {
        synchronized (lock) {
            if (closed) {
                return;
            }
            closed = true;

            IllegalStateException aggregate = null;
            for (TargetBinding<?> binding : bindings.values()) {
                try {
                    binding.target().close();
                } catch (RuntimeException failure) {
                    if (aggregate == null) {
                        aggregate = new IllegalStateException("one or more targets failed to close", failure);
                    } else {
                        aggregate.addSuppressed(failure);
                    }
                }
            }
            bindings.clear();
            latestBatch = RenderBatch.empty();
            lastSampledFrame = null;

            if (aggregate != null) {
                throw aggregate;
            }
        }
    }

    private static <O> RenderEntry<O> evaluateAndPublish(
            TargetBinding<O> binding,
            AnimationTargetRef ref,
            TargetEvaluationContext context
    ) {
        O currentOutput = binding.evaluator().evaluate(context);
        OutputState<O> outputState = binding.factory().create(
                context, currentOutput, currentOutput != null);
        TargetPublication<O> publication = new TargetPublication<>(
                ref,
                context.revision(),
                outputState);
        binding.target().publish(publication);
        binding.factory().commit(outputState);
        return new RenderEntry<>(binding.target(), publication);
    }

    private static <O> void sampleEntry(RenderEntry<O> entry, RenderSampleContext context) {
        entry.target().sample(entry.publication(), context);
    }

    private RenderEntry<?> previousEntry(AnimationTargetRef ref) {
        for (RenderEntry<?> entry : latestBatch.entries()) {
            if (entry.publication().ref().equals(ref)) {
                return entry;
            }
        }
        return null;
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("target registry is closed");
        }
    }

    private record RenderEntry<O>(
            AnimationTarget<O> target,
            TargetPublication<O> publication
    ) {
    }

    private record RenderBatch(long revision, List<RenderEntry<?>> entries) {

        private static RenderBatch empty() {
            return new RenderBatch(-1, List.of());
        }
    }
}

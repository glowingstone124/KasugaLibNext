package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Concrete transaction coordinator for one animation scope.
 *
 * <p>It owns orchestration only. Logical time, inputs, controller state, playback state and target
 * routing remain in their dedicated collaborators.
 */
public final class ManagedAnimationScope implements AnimationScope {

    private static final Logger LOG = LoggerFactory.getLogger(ManagedAnimationScope.class);

    private final UUID scopeId;
    private final RootTimeline rootTimeline;
    private final ScopeInputStore inputs;
    private final ControllerCoordinator controllers;
    private final PlaybackRegistry playbacks;
    private final PlaybackTimeGraph timeGraph;
    private final TargetRegistry targets;
    private final ScopeSnapshotPublisher publisher;
    private final PlaybackCommandApplier commandApplier;
    private final CommandTransaction commandTransaction;
    private final TimeEventScanner eventScanner = new TimeEventScanner();
    private final Map<PlaybackInstanceId, List<TimelineEventDefinition>> eventDefinitions;
    private final Consumer<ControlEvent> controlEventSink;
    private final PlaybackControlPort playbackPort = new ScopePlaybackControlPort();
    private boolean advancing;
    private boolean closed;

    private ManagedAnimationScope(Builder builder) {
        this.scopeId = builder.scopeId;
        this.rootTimeline = new RootTimeline(builder.policy);
        this.inputs = new ScopeInputStore();
        this.controllers = new ControllerCoordinator(builder.controllerBindings);
        this.playbacks = new PlaybackRegistry(scopeId);
        this.timeGraph = new PlaybackTimeGraph();
        this.targets = new TargetRegistry();
        this.publisher = new ScopeSnapshotPublisher();
        this.commandApplier = builder.commandApplierFactory == null
                ? builder.commandApplier
                : builder.commandApplierFactory.create(playbackPort);
        this.commandTransaction = new CommandTransaction();
        this.controlEventSink = builder.controlEventSink;
        builder.targetBindings.forEach(targets::register);
        Map<PlaybackInstanceId, List<TimelineEventDefinition>> configuredEvents = new HashMap<>();
        for (PlaybackRoot root : builder.playbackRoots) {
            PlaybackInstanceId id = playbacks.addRoot(root.definitionId(), root.binding());
            if (!root.events().isEmpty()) {
                configuredEvents.put(id, root.events());
            }
        }
        this.eventDefinitions = Map.copyOf(configuredEvents);
    }

    /**
     * Starts configuring a scope and its initial playback, controller, and target bindings.
     *
     * @param scopeId non-null identity of the scope, also used to qualify its playback IDs
     * @param policy non-null fixed-step duration and catch-up limit for host advances
     * @return an empty builder for that scope
     */
    public static Builder builder(UUID scopeId, LogicalStepPolicy policy) {
        return new Builder(scopeId, policy);
    }

    @Override
    public synchronized ScopeAdvanceResult advance(ScopeAdvance advance) {
        Objects.requireNonNull(advance, "advance");
        requireOpen();
        if (advancing) {
            throw new IllegalStateException("animation scope is already advancing");
        }
        advancing = true;
        try {
            return execute(rootTimeline.planAdvance(advance));
        } finally {
            advancing = false;
        }
    }

    @Override
    public AnimationInputPort inputPort() {
        return inputs.inputPort();
    }

    @Override
    public PlaybackControlPort playbackPort() {
        return playbackPort;
    }

    /**
     * Exposes target sampling separately from advancing logical time.
     *
     * @return the render endpoint that samples the latest completed target batch
     */
    public AnimationRenderPort renderPort() {
        return targets;
    }

    /**
     * Reads the revision without resolving playback state for a full view.
     *
     * @return the last committed revision, or zero before the first publication
     */
    public synchronized long currentRevision() {
        return publisher.currentRevision();
    }

    @Override
    public synchronized ScopeView view() {
        RootTimelineSnapshot timeline = rootTimeline.snapshot();
        List<PlaybackTimeResolution> times =
                timeGraph.resolve(playbacks, timeline.currentTime(), timeline.currentTime());
        return new ScopeView(
                scopeId,
                timeline.previousTime(),
                timeline.currentTime(),
                publisher.currentRevision(),
                timeline.paused(),
                closed,
                views(times));
    }

    @Override
    public synchronized ScopeAdvanceResult pause() {
        return executeControl(rootTimeline.planPause());
    }

    @Override
    public synchronized ScopeAdvanceResult resume() {
        return executeControl(rootTimeline.planResume());
    }

    @Override
    public synchronized ScopeAdvanceResult seek(double scopeTime) {
        return executeControl(rootTimeline.planSeek(scopeTime));
    }

    @Override
    public boolean isPaused() {
        return rootTimeline.snapshot().paused();
    }

    @Override
    public boolean isClosed() {
        return closed;
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        rootTimeline.close();
        publisher.close();
        targets.close();
    }

    private ScopeAdvanceResult executeControl(RootTimelinePlan plan) {
        requireOpen();
        if (advancing) {
            throw new IllegalStateException("animation scope is already advancing");
        }
        advancing = true;
        try {
            return execute(plan);
        } finally {
            advancing = false;
        }
    }

    private ScopeAdvanceResult execute(RootTimelinePlan plan) {
        long firstRevision = publisher.currentRevision();
        long lastRevision = firstRevision;
        List<TemporalStep> publishedSteps = new ArrayList<>(plan.steps().size());

        for (int index = 0; index < plan.steps().size(); index++) {
            TemporalStep step = plan.steps().get(index);
            ScopeInputSnapshot inputSnapshot = inputs.freeze();
            List<PlaybackTimeResolution> preStepTimes =
                    timeGraph.resolve(playbacks, step.previousTime(), step.currentTime());
            List<PlaybackView> preStepViews = views(preStepTimes);
            List<PlaybackEvent> playbackEvents =
                    scanEvents(step, preStepTimes);

            ControllerRound controllerRound;
            try {
                controllerRound = controllers.evaluate(new ControllerEvaluationContext(
                        step, inputSnapshot, preStepViews, playbackEvents, preStepTimes));
            } catch (RuntimeException failure) {
                return result(
                        publishedSteps, firstRevision, lastRevision, plan, true, failure);
            }
            List<PlaybackCommand> commands = controllerRound.commands();
            if (!commands.isEmpty() && commandApplier == null) {
                controllerRound.discard();
                return result(
                        publishedSteps,
                        firstRevision,
                        lastRevision,
                        plan,
                        true,
                        new IllegalStateException("playback command applier is not configured"));
            }

            List<CommandEnvelope> envelopes = envelopes(commands, index);
            CommandCommit commandCommit = commandTransaction.commit(envelopes, commandApplier);
            if (commandCommit.aborted()) {
                controllerRound.discard();
                return result(
                        publishedSteps,
                        firstRevision,
                        lastRevision,
                        plan,
                        true,
                        commandCommit.failure());
            }

            boolean finalStep = index == plan.steps().size() - 1;
            RootTimelineSnapshot stagedTimeline = new RootTimelineSnapshot(
                    step.previousTime(),
                    step.currentTime(),
                    finalStep ? plan.snapshot().accumulatorSeconds() : 0.0,
                    plan.snapshot().paused(),
                    false);
            rootTimeline.commit(new RootTimelinePlan(List.of(step), stagedTimeline, 0));
            inputs.commit(inputSnapshot);
            controllerRound.commit();

            List<PlaybackTimeResolution> postStepTimes =
                    timeGraph.resolve(playbacks, step.previousTime(), step.currentTime());
            ScopeSnapshot snapshot = publisher.publish(
                    step, stagedTimeline, inputSnapshot, postStepTimes);
            if (publishedSteps.isEmpty()) {
                firstRevision = snapshot.revision();
            }
            lastRevision = snapshot.revision();
            publishedSteps.add(step);

            targets.publish(new TargetEvaluationContext(
                    snapshot.revision(),
                    step,
                    stagedTimeline,
                    inputSnapshot,
                    views(postStepTimes),
                    postStepTimes));
            dispatchControlEvents(controllerRound.events());
        }
        if (plan.steps().isEmpty()) {
            rootTimeline.commit(plan);
        }
        return result(publishedSteps, firstRevision, lastRevision, plan, false, null);
    }

    private ScopeAdvanceResult result(
            List<TemporalStep> steps,
            long firstRevision,
            long lastRevision,
            RootTimelinePlan plan,
            boolean aborted,
            RuntimeException failure
    ) {
        RootTimelineSnapshot timeline = rootTimeline.snapshot();
        return new ScopeAdvanceResult(
                scopeId,
                steps,
                firstRevision,
                lastRevision,
                plan.droppedSteps(),
                timeline.paused(),
                closed,
                aborted,
                failure);
    }

    private List<CommandEnvelope> envelopes(List<PlaybackCommand> commands, int stepIndex) {
        if (commands.isEmpty()) return List.of();
        List<CommandEnvelope> envelopes = new ArrayList<>(commands.size());
        long candidateRevision = publisher.currentRevision() + 1;
        for (int index = 0; index < commands.size(); index++) {
            envelopes.add(new CommandEnvelope(
                    scopeId + ":" + candidateRevision + ":" + stepIndex + ":" + index,
                    CommandPriority.CONTROLLER,
                    stepIndex,
                    index,
                    commands.get(index)));
        }
        return List.copyOf(envelopes);
    }

    private List<PlaybackView> views(List<PlaybackTimeResolution> times) {
        if (times.isEmpty()) return List.of();
        List<PlaybackView> views = new ArrayList<>(times.size());
        for (PlaybackTimeResolution time : times) {
            PlaybackInstanceState state = playbacks.state(time.instanceId());
            views.add(new PlaybackView(
                    time.instanceId(),
                    time.definitionId(),
                    time.parentId().orElse(null),
                    time.currentSourceLocalTime(),
                    state.binding().speed(),
                    state.paused(),
                    time.active(),
                    time.completed()));
        }
        return List.copyOf(views);
    }

    private List<PlaybackEvent> scanEvents(
            TemporalStep step,
            List<PlaybackTimeResolution> times
    ) {
        if (eventDefinitions.isEmpty()) {
            return List.of();
        }
        EventScanPolicy policy = step.discontinuity() == TemporalDiscontinuity.SEEK
                ? EventScanPolicy.SKIP
                : EventScanPolicy.NORMAL;
        List<PlaybackEvent> events = new ArrayList<>();
        for (PlaybackTimeResolution time : times) {
            List<TimelineEventDefinition> definitions =
                    eventDefinitions.get(time.instanceId());
            if (definitions == null || definitions.isEmpty()) {
                continue;
            }
            events.addAll(eventScanner.scan(
                    time,
                    playbacks.state(time.instanceId()).binding(),
                    definitions,
                    policy));
        }
        return List.copyOf(events);
    }

    private void dispatchControlEvents(List<ControlEvent> events) {
        for (ControlEvent event : events) {
            try {
                controlEventSink.accept(event);
            } catch (RuntimeException failure) {
                LOG.error("Animation control event sink failed for {}", event.typeId(), failure);
            }
        }
    }

    private void requireOpen() {
        if (closed) {
            throw new IllegalStateException("animation scope is closed");
        }
    }

    /**
     * Configures one animation scope before it starts advancing.
     *
     * <p>Use separate controller and target bindings for separate scopes: each scope registers
     * the supplied binding objects and uses the state they carry.
     */
    public static final class Builder {

        private final UUID scopeId;
        private final LogicalStepPolicy policy;
        private final List<ControllerBinding<?>> controllerBindings = new ArrayList<>();
        private final List<TargetBinding<?>> targetBindings = new ArrayList<>();
        private final List<PlaybackRoot> playbackRoots = new ArrayList<>();
        private PlaybackCommandApplier commandApplier =
                command -> {
                    throw new CommandRejectedException(
                            "no playback command applier configured");
                };
        @Nullable
        private PlaybackCommandApplierFactory commandApplierFactory;
        private Consumer<ControlEvent> controlEventSink = ignored -> {
        };

        private Builder(UUID scopeId, LogicalStepPolicy policy) {
            this.scopeId = Objects.requireNonNull(scopeId, "scopeId");
            this.policy = Objects.requireNonNull(policy, "policy");
        }

        /**
         * Registers a controller with its state binding. Controllers evaluate in registration
         * order against the same pre-step inputs and playback view.
         *
         * @param binding non-null controller and state to register
         * @return this builder
         */
        public Builder controller(ControllerBinding<?> binding) {
            controllerBindings.add(Objects.requireNonNull(binding, "binding"));
            return this;
        }

        /**
         * Registers the evaluator, publication factory, and endpoint for one target address.
         * Committed outputs publish in registration order and the scope closes its endpoints.
         *
         * @param binding non-null target binding with an address unique within the scope
         * @return this builder
         */
        public Builder target(TargetBinding<?> binding) {
            targetBindings.add(Objects.requireNonNull(binding, "binding"));
            return this;
        }

        /**
         * Configures an existing applier for commands emitted by controllers. The default
         * applier rejects those commands; a registered
         * {@linkplain #commandApplierFactory(PlaybackCommandApplierFactory) factory} takes
         * precedence over the supplied applier.
         *
         * @param applier non-null command applier used when no factory is registered
         * @return this builder
         */
        public Builder commandApplier(PlaybackCommandApplier applier) {
            this.commandApplier = Objects.requireNonNull(applier, "applier");
            return this;
        }

        /**
         * Configures the factory that creates the command applier for each newly built scope.
         *
         * <p>The factory receives the owning scope's {@link PlaybackControlPort} during
         * construction, before the initial roots are registered. Use that port in a
         * {@linkplain PlaybackCommandApplier#begin() staged applier} such as
         * {@link ScopedPlaybackCommandApplier}. This factory takes precedence over
         * {@link #commandApplier(PlaybackCommandApplier)}.
         *
         * @param factory non-null factory that returns an applier
         * @return this builder
         */
        public Builder commandApplierFactory(PlaybackCommandApplierFactory factory) {
            this.commandApplierFactory = Objects.requireNonNull(factory, "factory");
            return this;
        }

        /**
         * Adds an initial root playback with no timeline events.
         *
         * @param definitionId non-blank playback definition identifier
         * @param binding non-null mapping from root time to source time
         * @return this builder
         */
        public Builder rootPlayback(String definitionId, PlaybackBinding binding) {
            return rootPlayback(definitionId, binding, List.of());
        }

        /**
         * Adds an initial root playback and the timeline events for that instance. Each
         * registration gets its own playback ID at build time, including repeated definition IDs.
         *
         * <p>Event offsets are in seconds from the start of the source window. The scope scans
         * them on advancing steps and supplies the results to controllers, skipping crossings
         * caused by a scope seek.
         *
         * @param definitionId non-blank playback definition identifier
         * @param binding non-null mapping from root time to source time
         * @param events non-null list of non-null event definitions, copied at registration
         * @return this builder
         */
        public Builder rootPlayback(
                String definitionId,
                PlaybackBinding binding,
                List<TimelineEventDefinition> events
        ) {
            PlaybackRoot root = new PlaybackRoot(
                    Objects.requireNonNull(definitionId, "definitionId"),
                    Objects.requireNonNull(binding, "binding"),
                    List.copyOf(Objects.requireNonNull(events, "events")));
            playbackRoots.add(root);
            return this;
        }

        /**
         * Sets the synchronous receiver for {@link ControlEvent control events} from this scope.
         *
         * <p>For each committed logical step, the receiver runs on the calling thread after
         * the logical snapshot and target batch have been published. Dispatch follows controller
         * registration order and each controller's frame list order, including repeated IDs.
         *
         * <p>A receiver's {@link RuntimeException} is logged. Dispatch continues with the
         * remaining events and the step remains committed.
         *
         * @param sink non-null receiver, replacing the previous receiver or the default no-op
         * @return this builder
         */
        public Builder controlEventSink(Consumer<ControlEvent> sink) {
            this.controlEventSink = Objects.requireNonNull(sink, "sink");
            return this;
        }

        /**
         * Creates a scope at logical time zero with the configured bindings and initial roots.
         *
         * @return the open, unpaused scope
         * @throws IllegalArgumentException if a target address is repeated or a root definition ID is blank
         */
        public ManagedAnimationScope build() {
            return new ManagedAnimationScope(this);
        }
    }

    private record PlaybackRoot(
            String definitionId,
            PlaybackBinding binding,
            List<TimelineEventDefinition> events
    ) {
    }

    private final class ScopePlaybackControlPort implements PlaybackControlPort {

        @Override
        public PlaybackInstanceId addRoot(
                String definitionId,
                PlaybackBinding binding
        ) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                return playbacks.addRoot(definitionId, binding);
            }
        }

        @Override
        public PlaybackInstanceId addChild(
                PlaybackInstanceId parentId,
                String definitionId,
                PlaybackBinding binding
        ) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                return playbacks.addChild(parentId, definitionId, binding);
            }
        }

        @Override
        public void stopSubtree(PlaybackInstanceId rootId) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                playbacks.stopSubtree(rootId);
            }
        }

        @Override
        public void pauseSubtree(PlaybackInstanceId rootId) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                playbacks.pauseSubtree(rootId, rootTimeline.snapshot().currentTime());
            }
        }

        @Override
        public void resumeSubtree(PlaybackInstanceId rootId) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                playbacks.resumeSubtree(rootId, rootTimeline.snapshot().currentTime());
            }
        }

        @Override
        public void setSpeed(PlaybackInstanceId id, double speed) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                playbacks.setSpeed(id, speed);
            }
        }

        @Override
        public void setBoundaryPolicy(
                PlaybackInstanceId id,
                PlaybackBoundaryPolicy policy
        ) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                playbacks.setBoundaryPolicy(id, policy);
            }
        }

        @Override
        public void seek(PlaybackInstanceId id, double sourceTime) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                playbacks.seek(id, rootTimeline.snapshot().currentTime(), sourceTime);
            }
        }

        @Override
        public void replace(PlaybackInstanceId id, String definitionId) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                playbacks.replace(id, definitionId);
            }
        }

        @Override
        public void replace(
                PlaybackInstanceId id,
                String definitionId,
                PlaybackBinding binding
        ) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                playbacks.replace(id, definitionId, binding);
            }
        }

        @Override
        public PlaybackInstanceState state(PlaybackInstanceId id) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                return playbacks.state(id);
            }
        }

        @Override
        public List<PlaybackView> views() {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                return ManagedAnimationScope.this.views(timeGraph.resolve(
                        playbacks,
                        rootTimeline.snapshot().currentTime(),
                        rootTimeline.snapshot().currentTime()));
            }
        }

        @Override
        public PlaybackRegistrySnapshot snapshot() {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                return playbacks.snapshot();
            }
        }

        @Override
        public void restore(PlaybackRegistrySnapshot snapshot) {
            synchronized (ManagedAnimationScope.this) {
                requireOpen();
                playbacks.restore(snapshot);
            }
        }
    }
}

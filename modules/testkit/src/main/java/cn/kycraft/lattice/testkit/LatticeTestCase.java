package cn.kycraft.lattice.testkit;

import cn.kycraft.lattice.testkit.internal.GameOperations;
import cn.kycraft.lattice.testkit.internal.ThreadBridgeRuntime;

import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Base class for a test executed as prepare, execute, and cleanup on the runner thread.
 * Use {@link #step(String, int, TestAction)} to record bounded actions; use the
 * thread bridge or the provided facades for work that belongs on a game thread.
 * All three hooks share a context until cleanup completes.
 */
public abstract class LatticeTestCase {
    private TestContext context;
    private TestWorld world;
    private TestPlayer player;
    private TestInput input;
    private TestClient client;
    private GameOperations operations;
    private StepSink stepSink;
    private static final ScheduledExecutorService DEADLINES = Executors.newSingleThreadScheduledExecutor(r -> { Thread t = new Thread(r, "lattice-testkit-step-deadlines"); t.setDaemon(true); return t; });
    private static final long UNRESPONSIVE_ACTION_GRACE_MILLIS = 100;
    /**
     * Runs setup on the bound execution before its test body. The default does nothing.
     * If setup fails, the executor records a prepare failure and still attempts cleanup.
     *
     * @param context the live context shared by this case's hooks
     * @throws Exception if preparing the fixture or test state fails
     */
    protected void prepare(TestContext context) throws Exception {}
    /**
     * Runs the test body after preparation succeeds. A passing execution must record at
     * least one step across its lifecycle; assertions alone do not create a step.
     *
     * @param context the live context used during setup and cleanup
     * @throws Exception if the test cannot complete successfully
     */
    protected abstract void execute(TestContext context) throws Exception;
    /**
     * Releases resources for this case while its context is still open, including after
     * a prepare or execute failure. The executor gives this hook its own bounded cleanup
     * period; the default does nothing.
     *
     * @param context the context that was bound for this execution
     * @throws Exception if cleanup fails; the executor preserves an earlier primary failure
     */
    protected void cleanup(TestContext context) throws Exception {}
    final void bind(TestContext context, GameOperations operations, StepSink stepSink) {
        if (this.context != null) throw new IllegalStateException("A test instance can only run once");
        this.context = Objects.requireNonNull(context); this.operations = Objects.requireNonNull(operations); this.stepSink = Objects.requireNonNull(stepSink);
        this.world = new TestWorld(context, operations); this.player = new TestPlayer(context, operations); this.input = new TestInput(context, operations);
        this.client = new TestClient(context, operations);
    }
    final void invokePrepare() throws Exception { prepare(requireContext()); }
    final void invokeExecute() throws Exception { execute(requireContext()); }
    final void invokeCleanup() throws Exception { cleanup(requireContext()); }
    final void unbind() { if (context != null) context.closeContext(); context = null; world = null; player = null; input = null; client = null; operations = null; stepSink = null; }
    private TestContext requireContext() { if (context == null) throw new IllegalStateException("Test case is not bound to a live execution"); context.ensureOpen(); return context; }
    /**
     * Accesses the bound facade for fixture loading, world queries and tick-bounded
     * operations. Individual operations check their declared and available capabilities.
     *
     * @return the world facade for this execution
     * @throws IllegalStateException if the case has no open execution
     */
    protected final TestWorld world() { requireContext(); return world; }
    /**
     * Accesses managed player controls and state queries for this case. Invoke player
     * operations inside a step with the capabilities the operation requires.
     *
     * @return the player facade bound to this execution
     * @throws IllegalStateException if the case has no open execution
     */
    protected final TestPlayer player() { requireContext(); return player; }
    /**
     * Accesses logical keys, mouse buttons and pointer motion for the current test.
     * Input actions use the current step's budget.
     *
     * @return the input facade bound to this execution
     * @throws IllegalStateException if the case has no open execution
     */
    protected final TestInput input() { requireContext(); return input; }
    /**
     * Accesses the settings, resource reload and shader facades for this execution. Invoke client
     * operations inside a test step with the corresponding declared and available capabilities.
     *
     * @return client facade bound to this execution
     * @throws IllegalStateException if the case has no open execution
     */
    protected final TestClient client() { requireContext(); return client; }
    /**
     * Checks a condition against {@code true}. A failure identifies the active step, or
     * uses the supplied label when called outside a step.
     *
     * @param step assertion label included in diagnostics
     * @param condition result to check
     * @throws IllegalStateException if the case has no open execution
     * @throws TestFailure if the condition is false
     */
    protected final void assertTrue(String step, boolean condition) {
        requireContext();
        if (!condition) throw new TestFailure(context.testId(), activeOr(step), TestValue.of(true), TestValue.of(false), tickOrNull(), "assertTrue failed: " + step);
    }
    /**
     * Compares the strict report values produced from both arguments, including supported
     * testkit snapshots and references. Structured inputs are compared by their JSON-form
     * values; for example, two arrays with equal elements can compare equal.
     *
     * @param step assertion label, also used as the failure's step ID outside a step
     * @param expected expected report value
     * @param actual observed report value
     * @throws IllegalStateException if the case has no open execution
     * @throws IllegalArgumentException if an input cannot be represented as a strict test value
     * @throws TestFailure if the converted values differ
     */
    protected final void assertEquals(String step, Object expected, Object actual) {
        requireContext(); TestValue expectedValue = TestValue.of(jsonValue(expected)); TestValue actualValue = TestValue.of(jsonValue(actual));
        if (!Objects.equals(expectedValue.toJsonValue(), actualValue.toJsonValue()))
            throw new TestFailure(context.testId(), activeOr(step), expectedValue, actualValue, tickOrNull(), "assertEquals failed: " + step);
    }
    /**
     * Runs one named action on the current runner thread and records its result or failure.
     * The tick budget starts when a bridged action reaches its target thread; a separate
     * wall-clock budget applies from step entry. On expiry the executor requests interruption,
     * so blocking actions should respond promptly.
     *
     * @param <T> action result type
     * @param id nonblank step identifier used in the report
     * @param timeoutTicks positive tick budget
     * @param action action to run synchronously
     * @return the value returned by the action, including {@code null}
     * @throws IllegalArgumentException if the ID is blank or null, or the budget is not positive
     * @throws IllegalStateException if the case has no open execution or a step is already active
     * @throws NullPointerException if the action is null
     * @throws TestTimeout if the step or lifecycle deadline expires
     * @throws Exception if the action throws a checked exception
     */
    protected final <T> T step(String id, int timeoutTicks, TestAction<T> action) throws Exception {
        TestContext ctx = requireContext(); Objects.requireNonNull(action, "action");
        if (id == null || id.isBlank()) throw new IllegalArgumentException("step id must not be blank");
        if (timeoutTicks < 1) throw new IllegalArgumentException("timeoutTicks must be positive");
        if (TestLifecycleWatchdog.expiredFor(Thread.currentThread())) throw new TestTimeout("TEST_LIFECYCLE_TIMEOUT: watchdog stopped further steps");
        if (ctx.currentStepId() != null) throw new IllegalStateException("Nested steps are not supported");
        long startedNanos = System.nanoTime(); Instant startedAt = Instant.now();
        AtomicLong startTick = new AtomicLong(-1);
        Thread runner = Thread.currentThread();
        ctx.enterStep(id, timeoutTicks, 0); stepSink.started(id, timeoutTicks, startedAt, -1);
        ThreadBridgeRuntime.beginStep(tick -> {
            if (startTick.compareAndSet(-1, tick)) {
                ctx.markCurrentStepStartedTick(tick);
                stepSink.targetTickStarted(id, tick);
            }
        });
        long wallNanos = TimeUnit.MILLISECONDS.toNanos(Math.max(5000L, (long) timeoutTicks * 250L));
        AtomicBoolean timedOut = new AtomicBoolean(); AtomicBoolean actionReturned = new AtomicBoolean();
        AtomicReference<ScheduledFuture<?>> abort = new AtomicReference<>();
        var deadline = DEADLINES.scheduleAtFixedRate(() -> {
            if (actionReturned.get() || timedOut.get()) return;
            long enteredAtTick = startTick.get();
            long nowTick = currentServerTickOrUnknown();
            boolean tickExpired = enteredAtTick >= 0 && nowTick >= enteredAtTick && nowTick - enteredAtTick >= timeoutTicks;
            if (System.nanoTime() - startedNanos >= wallNanos || tickExpired) {
                if (timedOut.compareAndSet(false, true)) {
                    runner.interrupt();
                    abort.set(DEADLINES.schedule(() -> {
                        if (!actionReturned.get()) Runtime.getRuntime().halt(124);
                    }, UNRESPONSIVE_ACTION_GRACE_MILLIS, TimeUnit.MILLISECONDS));
                }
            }
        }, 20, 20, TimeUnit.MILLISECONDS);
        Throwable failure = null; T value = null;
        try {
            try { value = action.run(); }
            catch (Throwable thrown) { failure = thrown; }
            finally { actionReturned.set(true); }
            long enteredAtTick = startTick.get();
            long nowTick = currentServerTickOrUnknown();
            if (System.nanoTime() - startedNanos >= wallNanos
                    || (enteredAtTick >= 0 && nowTick >= enteredAtTick && nowTick - enteredAtTick >= timeoutTicks)) timedOut.set(true);
            if (timedOut.get()) {
                TestTimeout timeout = new TestTimeout("step " + id + " exceeded tick/wall deadline");
                if (failure != null) timeout.addSuppressed(failure);
                failure = timeout;
            }
        } finally {
            actionReturned.set(true); deadline.cancel(false);
            ScheduledFuture<?> forceStop = abort.get(); if (forceStop != null) forceStop.cancel(false);
            ThreadBridgeRuntime.endStep();
            long endTick = startTick.get() < 0 ? -1 : currentServerTickOrUnknown();
            ctx.clearStep();
            stepSink.finished(id, value, failure, timedOut.get(), startedAt, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos), startTick.get(), endTick);
        }
        if (failure instanceof Exception exception) throw exception;
        if (failure instanceof Error error) throw error;
        if (failure != null) throw new RuntimeException(failure);
        return value;
    }
    private static long currentServerTickOrUnknown() {
        try { return ThreadBridgeRuntime.currentTick(ThreadBridgeRuntime.Target.SERVER); }
        catch (RuntimeException unavailable) { return -1; }
    }
    /**
     * Captures an image through the configured backend and adds its evidence reference
     * to the current execution's collector.
     *
     * @param stepName non-null label passed to the capture backend
     * @return the evidence reference returned by that backend
     * @throws IllegalStateException if the case has no open execution
     * @throws TestFailure if client rendering is undeclared or unavailable, or there is no active step
     * @throws NullPointerException if the label is null
     */
    @RequiresCapability(TestCapability.CLIENT_RENDERING) protected final EvidenceRef capture(String stepName) {
        requireContext(); context.capabilityGuard().require(TestCapability.CLIENT_RENDERING);
        if (context.currentStepId() == null) throw new TestFailure(context.testId(), null, null, null, null, "ACTION_REQUIRES_STEP");
        EvidenceRef evidence = operations.capture(Objects.requireNonNull(stepName)); context.evidenceCollector().add(evidence); return evidence;
    }
    private String activeOr(String assertion) { return context.currentStepId() == null ? assertion : context.currentStepId(); }
    private Long tickOrNull() { return context.currentStepId() == null ? null : context.currentStepStartedTick(); }
    static Object jsonValue(Object value) {
        if (value instanceof TestValue testValue) return testValue.toJsonValue();
        if (value instanceof EvidenceRef evidence) return evidence.relativePath();
        if (value instanceof PlayerSnapshot player) return java.util.Map.of("position", player.position().toJsonValue(), "eyePosition", player.eyePosition().toJsonValue(), "yaw", player.yaw(), "pitch", player.pitch());
        if (value instanceof PlayerRotation rotation) return java.util.Map.of("yaw", rotation.yaw(), "pitch", rotation.pitch());
        if (value instanceof BlockPos pos) return java.util.Map.of("x", pos.x(), "y", pos.y(), "z", pos.z());
        if (value instanceof EntityRef entity) { java.util.Map<String,Object> map = new java.util.LinkedHashMap<>(); map.put("uuid", entity.uuid().toString()); map.put("typeId", entity.typeId()); map.put("lastSeenPos", entity.lastSeenPos().toJsonValue()); map.put("tag", entity.tag().orElse(null)); return map; }
        if (value instanceof ItemId item) return item.value();
        if (value instanceof SaveRef save) return save.id();
        if (value instanceof ShaderState shaders) return shaders.toJsonValue();
        if (value instanceof java.util.UUID uuid) return uuid.toString();
        if (value instanceof Enum<?> enumeration) return enumeration.name();
        if (value instanceof java.util.Optional<?> optional) return optional.map(LatticeTestCase::jsonValue).orElse(null);
        return value;
    }

    interface StepSink {
        void started(String id, int timeoutTicks, Instant startedAt, long startTick);
        void targetTickStarted(String id, long tick);
        void finished(String id, Object actual, Throwable failure, boolean timedOut, Instant startedAt, long durationMs, long startTick, long endTick);
    }
}

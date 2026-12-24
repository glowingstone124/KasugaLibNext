package cn.kycraft.lattice.rendering.output;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Fans one completed view out to synchronous consumers on the owning render thread. A view is captured
 * at most once per publication and all its recipients borrow the same read-only resource. Register an
 * output in mirror or offscreen-only mode and use the returned {@link Delivery} to decide whether to
 * present the normal screen.
 *
 * @param <T> backend resource exposed by a captured frame
 */
public final class FrameOutputRouter<T> implements AutoCloseable {
    private final Map<String, View> views = new LinkedHashMap<>();
    private final Map<String, Long> frames = new HashMap<>();
    private final Runnable checkThread;
    private final Supplier<? extends FrameOutputTarget<T>> defaultFactory;
    private boolean publishing;
    private boolean pendingRemoval;
    private boolean closed;

    /**
     * Creates a router with no thread assertion or default factory. Supply a target factory with each
     * registration.
     */
    public FrameOutputRouter() { this(() -> {}); }

    /**
     * Creates a router with a caller-supplied thread check and per-registration factories.
     *
     * @param checkThread assertion invoked before guarded routing operations
     * @throws NullPointerException if the thread check is null
     */
    public FrameOutputRouter(Runnable checkThread) { this(checkThread, null); }

    /**
     * Creates a router with a thread check and optional default target factory. A view allocates its
     * target lazily on its first eligible publication.
     *
     * @param checkThread assertion invoked before guarded routing operations
     * @param factory default supplier for registrations without an explicit factory, or null
     * @throws NullPointerException if the thread check is null
     */
    public FrameOutputRouter(Runnable checkThread, Supplier<? extends FrameOutputTarget<T>> factory) {
        this.checkThread = Objects.requireNonNull(checkThread);
        this.defaultFactory = factory;
    }

    /**
     * Outcome used to decide screen presentation after a routing attempt. A router-produced result
     * contains a read-only list of capture, callback or deferred-cleanup exceptions.
     *
     * @param delivered number of registrations still holding this frame after all callbacks
     * @param suppressScreen true if a surviving offscreen-only registration holds this frame
     * @param failures exceptions reported during this publication, in collection order
     */
    public record Delivery(int delivered, boolean suppressScreen, List<Exception> failures) {}

    /**
     * Checks whether any registration for the view is both open and receiving. Suspended registrations
     * keep their shared target alive but are not receivers.
     *
     * @param viewId id of the completed view
     * @return true when publication to this view has an eligible recipient
     */
    public boolean hasOutputs(String viewId) {
        checkThread.run();
        View view = views.get(viewId);
        if (view == null) return false;
        for (int i = 0; i < view.outputs.size(); i++) {
            Registration output = view.outputs.get(i);
            if (!output.closed && output.receiving) return true;
        }
        return false;
    }

    /**
     * Registers a consumer using the router’s default factory. The first registration for a view
     * selects the target factory used by all consumers of that view.
     *
     * @param viewId id of the completed view
     * @param mode mirror normal presentation or request offscreen-only presentation
     * @param consumer synchronous render-thread frame consumer
     * @return an initially receiving registration, owned by the caller
     * @throws IllegalStateException if no default factory is configured or the router is closed
     * @throws IllegalArgumentException if the view id is null or blank
     * @throws NullPointerException if the mode or consumer is null
     */
    public Registration register(String viewId, FrameOutputMode mode, Consumer<OutputFrame<T>> consumer) {
        if (defaultFactory == null) throw new IllegalStateException("No default output target factory");
        return register(viewId, mode, defaultFactory, consumer);
    }

    /**
     * Registers a receiving consumer and selects the supplier only when creating a new view. Later
     * registrations for the same live view share its target. A registration added during publication
     * begins receiving on a subsequent publication.
     *
     * @param viewId id of the completed view
     * @param mode mirror normal presentation or request offscreen-only presentation
     * @param factory supplier used to create this view’s target on demand
     * @param consumer synchronous render-thread frame consumer
     * @return an initially receiving registration, owned by the caller
     * @throws IllegalStateException if the router is closed
     * @throws IllegalArgumentException if the view id is null or blank
     * @throws NullPointerException if mode, factory or consumer is null
     */
    public Registration register(String viewId, FrameOutputMode mode,
                                 Supplier<? extends FrameOutputTarget<T>> factory,
                                 Consumer<OutputFrame<T>> consumer) {
        checkThread.run();
        if (closed) throw new IllegalStateException("Frame output router is closed");
        if (viewId == null || viewId.isBlank()) throw new IllegalArgumentException("A view ID is required");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(factory, "factory");
        Objects.requireNonNull(consumer, "consumer");
        View view = views.computeIfAbsent(viewId, id -> new View(id, factory));
        Registration output = new Registration(view, mode, consumer);
        view.outputs.add(output);
        return output;
    }

    /**
     * Captures a source view once and synchronously offers its frame to the receiving registrations
     * present when publication began. Eligible handles receive their latest-frame reference before the
     * first callback. A failed consumer is detached; a capture failure detaches that view’s
     * registrations. Zero or negative dimensions and views without receivers skip capture and
     * numbering. Each capture attempt increments the per-view frame number, even if capture fails.
     *
     * @param viewId id of the completed view
     * @param width destination width in pixels
     * @param height destination height in pixels
     * @param blitter operation that draws the already-completed view into the selected destination
     * @return surviving delivery count, screen-suppression decision and collected exceptions
     * @throws IllegalStateException if the router is closed or another publication is in progress
     * @throws IllegalArgumentException if the view id is null or blank
     * @throws NullPointerException if the blitter is null
     */
    public Delivery publish(String viewId, int width, int height, FrameBlitter blitter) {
        checkThread.run();
        if (closed) throw new IllegalStateException("Frame output router is closed");
        if (publishing) throw new IllegalStateException("Recursive frame publication");
        Objects.requireNonNull(blitter, "blitter");
        if (viewId == null || viewId.isBlank()) throw new IllegalArgumentException("A view ID is required");
        if (width <= 0 || height <= 0 || !hasOutputs(viewId)) return new Delivery(0, false, List.of());
        View view = views.get(viewId);
        long frameNumber = frames.merge(viewId, 1L, Long::sum);
        // Callbacks may append registrations. Removals are deferred until all
        // borrowers return, so this fixed prefix remains stable without a copy.
        int recipients = view.outputs.size();
        List<Exception> failures = new ArrayList<>();
        int count = 0;
        boolean suppressScreen = false;
        publishing = true;
        try {
            for (int i = 0; i < recipients; i++) view.outputs.get(i).latest = null;
            OutputFrame<T> frame = null;
            try {
                if (view.target == null) view.target = Objects.requireNonNull(view.factory.get(), "output target");
                T resource = Objects.requireNonNull(view.target.capture(blitter, width, height), "output resource");
                frame = new OutputFrame<>(viewId, frameNumber, width, height, resource);
            } catch (Exception failure) {
                failures.add(failure);
                for (Registration output : view.outputs) output.detach();
            }
            if (frame != null) {
                for (int i = 0; i < recipients; i++) {
                    Registration output = view.outputs.get(i);
                    if (!output.closed && output.receiving) output.latest = frame;
                }
                for (int i = 0; i < recipients; i++) {
                    Registration output = view.outputs.get(i);
                    if (output.latest != frame) continue;
                    try {
                        output.consumer.accept(frame);
                    } catch (Exception failure) {
                        output.detach();
                        failures.add(failure);
                    }
                }
                // A later callback may have closed or suspended an earlier one.
                for (int i = 0; i < recipients; i++) {
                    Registration output = view.outputs.get(i);
                    if (output.latest != frame) continue;
                    count++;
                    suppressScreen |= output.mode == FrameOutputMode.OFFSCREEN_ONLY;
                }
            }
        } finally {
            publishing = false;
            if (pendingRemoval) retireEmptyViews(failures);
        }
        return new Delivery(count, suppressScreen, List.copyOf(failures));
    }

    private void retireEmptyViews(List<Exception> failures) {
        pendingRemoval = false;
        for (View view : List.copyOf(views.values())) {
            view.outputs.removeIf(output -> output.closed);
            if (!view.outputs.isEmpty()) continue;
            views.remove(view.id);
            FrameOutputTarget<T> retired = view.target;
            view.target = null;
            if (retired != null) try { retired.close(); }
            catch (Exception failure) { failures.add(failure); }
        }
    }

    /**
     * Closes every registration, clears frame numbering and retires view-owned storage. During
     * publication, retirement is deferred until borrowed frames have returned, and cleanup exceptions
     * are reported by that publication. Subsequent calls perform only the thread check.
     *
     * @throws Exception if closing storage outside a publication fails, with later distinct cleanup
     *     failures suppressed
     */
    @Override
    public void close() throws Exception {
        checkThread.run();
        if (closed) return;
        closed = true;
        for (View view : views.values()) for (Registration output : view.outputs) output.detach();
        frames.clear();
        if (!publishing) {
            List<Exception> failures = new ArrayList<>();
            retireEmptyViews(failures);
            throwCleanupFailures(failures);
        }
    }

    private static void throwCleanupFailures(List<Exception> failures) throws Exception {
        if (failures.isEmpty()) return;
        Exception first = failures.getFirst();
        for (int i = 1; i < failures.size(); i++) if (failures.get(i) != first) first.addSuppressed(failures.get(i));
        throw first;
    }

    private final class View {
        final String id;
        final Supplier<? extends FrameOutputTarget<T>> factory;
        final List<Registration> outputs = new ArrayList<>();
        FrameOutputTarget<T> target;

        View(String id, Supplier<? extends FrameOutputTarget<T>> factory) {
            this.id = id;
            this.factory = factory;
        }
    }

    /**
     * One subscription to a view. Use it on the owning render thread to suspend delivery, inspect a
     * borrowed frame, or close the subscription and release its share of the target.
     */
    public final class Registration implements AutoCloseable {
        private final View view;
        private final FrameOutputMode mode;
        private final Consumer<OutputFrame<T>> consumer;
        private OutputFrame<T> latest;
        private boolean receiving = true;
        private boolean closed;

        private Registration(View view, FrameOutputMode mode, Consumer<OutputFrame<T>> consumer) {
            this.view = view;
            this.mode = mode;
            this.consumer = consumer;
        }

        /**
         * Reads the id that selected this registration’s shared view.
         *
         * @return original view id
         */
        public String viewId() { return view.id; }
        /**
         * Checks whether the registration has been explicitly closed or detached by routing or router
         * shutdown.
         *
         * @return true once the registration has been detached
         */
        public boolean isClosed() { return closed; }
        /**
         * Exposes the latest frame borrowed by this registration. Suspending or closing clears this
         * reference. To retain pixels across publications or target retirement, copy them into storage
         * you own.
         *
         * @return the current borrowed frame, or an empty value before delivery or after clearing
         */
        public Optional<OutputFrame<T>> latest() { return Optional.ofNullable(latest); }

        /**
         * Suspends or resumes this subscription without closing its view or affecting peers. Suspending
         * discards its latest-frame reference; resuming waits for another publication.
         *
         * @param receiving true to receive future frames, false to suspend delivery
         * @throws IllegalStateException if this registration is closed
         */
        public void setReceiving(boolean receiving) {
            checkThread.run();
            if (closed) throw new IllegalStateException("Output closed");
            this.receiving = receiving;
            if (!receiving) latest = null;
        }

        private void detach() {
            closed = true;
            latest = null;
            pendingRemoval = true;
        }

        /**
         * Detaches this registration and clears its latest frame. The router retires the shared target
         * after the last registration closes, deferring retirement while callbacks hold a frame.
         * Closing the same registration again is idempotent after the thread check.
         *
         * @throws Exception if immediate retirement of a target fails
         */
        @Override
        public void close() throws Exception {
            checkThread.run();
            if (closed) return;
            detach();
            // Shared storage remains alive through all callbacks and until the
            // last consumer closes. Replacements opened here reuse the same view.
            if (!publishing) {
                List<Exception> failures = new ArrayList<>();
                retireEmptyViews(failures);
                throwCleanupFailures(failures);
            }
        }
    }
}

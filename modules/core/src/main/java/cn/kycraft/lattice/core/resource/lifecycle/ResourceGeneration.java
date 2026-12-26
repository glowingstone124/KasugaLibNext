package cn.kycraft.lattice.core.resource.lifecycle;

import cn.kycraft.lattice.core.resource.source.ResourceSnapshot;
import cn.kycraft.lattice.core.resource.view.ResourceCatalog;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Resource publication retained by explicit leases. Retirement prevents new leases and invokes each
 * consumer's {@link PreparedConsumerBatch#retire()} hook. Existing leases postpone disposal but do
 * not prevent consumers from revoking operations.
 */
public final class ResourceGeneration implements AutoCloseable {
    private final ResourceCatalog catalog;
    private final List<ResourceSnapshot> snapshots;
    private final Map<String, PreparedConsumerBatch> consumers;
    private int references = 1;
    private boolean retired;
    private final java.util.concurrent.Executor disposalExecutor;
    private final java.util.concurrent.CompletableFuture<Void> disposal = new java.util.concurrent.CompletableFuture<>();
    /**
     * Owns one publication and disposes it inline on the thread that releases its final
     * reference. Snapshot and consumer collection membership is copied at construction.
     *
     * @param catalog catalog of this scope and generation
     * @param snapshots captured sources to close after the consumers
     * @param consumers prepared batches by entry-point ID, in publication order
     */
    public ResourceGeneration(ResourceCatalog catalog, List<ResourceSnapshot> snapshots, Map<String, PreparedConsumerBatch> consumers) {
        this(catalog, snapshots, consumers, Runnable::run);
    }
    /**
     * Owns one publication and schedules its final resource disposal on the supplied executor.
     * Retirement visits consumers in input iteration order. Disposal closes consumers in reverse
     * order, followed by snapshots in reverse input order.
     *
     * @param catalog catalog of this scope and generation
     * @param snapshots snapshot objects whose ownership transfers to the generation
     * @param consumers prepared batch objects to retain by entry-point ID
     * @param disposalExecutor executor used when the final owner or lease reference is released
     * @throws NullPointerException if the executor, a collection or a snapshot entry is null
     */
    public ResourceGeneration(ResourceCatalog catalog, List<ResourceSnapshot> snapshots, Map<String, PreparedConsumerBatch> consumers,
                              java.util.concurrent.Executor disposalExecutor) {
        this.catalog = catalog; this.snapshots = List.copyOf(snapshots); this.consumers = Collections.unmodifiableMap(new LinkedHashMap<>(consumers));
        this.disposalExecutor = java.util.Objects.requireNonNull(disposalExecutor);
    }
    /**
     * Observes disposal after retirement and release of the last lease. Closing the generation does
     * not await disposal.
     *
     * @return a stage that completes when cleanup finishes, or exceptionally if disposal fails
     */
    public java.util.concurrent.CompletionStage<Void> disposal() { return disposal.minimalCompletionStage(); }
    /**
     * Returns the catalog associated with this publication. Acquire a {@link #lease()} while
     * the generation is active to keep its underlying resources available during use.
     *
     * @return the catalog supplied at construction
     */
    public ResourceCatalog catalog() { return catalog; }
    /**
     * Exposes the publication's read-only map of prepared consumer batches. The map
     * preserves input iteration order and holds the original batch instances.
     *
     * @return entry-point IDs mapped to their prepared batches
     */
    public Map<String, PreparedConsumerBatch> consumers() { return consumers; }
    /**
     * Retains this generation's resources until the returned lease is closed.
     *
     * @return an independently owned lease
     * @throws IllegalStateException if the generation has retired
     */
    public synchronized Lease lease() {
        if (retired) throw new IllegalStateException("STALE_REFERENCE: retired generation");
        references++; return new Lease();
    }
    /**
     * Acquire a counted reference with {@link ResourceGeneration#lease()}. An open lease
     * can still read its catalog after retirement; each consumer controls how its retained
     * value behaves after its retirement hook.
     */
    public final class Lease implements AutoCloseable {
        private final AtomicBoolean closed = new AtomicBoolean();
        /**
         * Accesses the associated catalog while this lease remains open.
         *
         * @return the owning generation's catalog
         * @throws IllegalStateException if this lease was closed
         */
        public ResourceCatalog catalog() {
            if (closed.get()) throw new IllegalStateException("STALE_REFERENCE: generation lease closed");
            return catalog;
        }
        /**
         * Reads a consumer value through this lease. A lease keeps resources alive but does not
         * guarantee that a retired consumer still accepts new operations.
         *
         * @param id entry point ID
         * @return the consumer's published value
         * @throws IllegalStateException if the lease is closed
         * @throws IllegalArgumentException if the consumer does not exist
         */
        public Object consumer(String id) {
            catalog(); PreparedConsumerBatch batch = consumers.get(id);
            if (batch == null) throw new IllegalArgumentException("Unknown consumer: " + id);
            return batch.value();
        }
        /**
         * Releases this lease exactly once. If the generation has retired and this was its final
         * reference, the configured executor receives the disposal task. Observe
         * {@link ResourceGeneration#disposal()} for completion.
         *
         * @throws Exception if submission of final disposal fails
         */
        @Override public void close() throws Exception { if (closed.compareAndSet(false, true)) release(); }
    }
    private void release() throws Exception {
        boolean dispose;
        synchronized (this) { dispose = --references == 0; }
        if (dispose) {
            try {
                disposalExecutor.execute(() -> {
                    try { dispose(); disposal.complete(null); }
                    catch (Exception e) { disposal.completeExceptionally(e); }
                });
            } catch (RuntimeException e) { disposal.completeExceptionally(e); throw e; }
        }
    }
    /**
     * Retires the generation once, rejects new leases, invokes each consumer's retirement hook,
     * and releases the publication owner's reference. Existing leases delay final disposal.
     * Use {@link #disposal()} to observe the outcome of final resource cleanup.
     *
     * @throws Exception if a retirement hook fails or final disposal cannot be scheduled
     */
    @Override public void close() throws Exception {
        synchronized (this) { if (retired) return; retired = true; }
        RuntimeException failure = null;
        for (PreparedConsumerBatch batch : consumers.values()) {
            try { batch.retire(); } catch (RuntimeException e) { if (failure == null) failure = e; else failure.addSuppressed(e); }
        }
        try { release(); } catch (Exception e) { if (failure == null) failure = new IllegalStateException(e); else failure.addSuppressed(e); }
        if (failure != null) throw failure;
    }
    private void dispose() throws Exception {
        List<AutoCloseable> closeables = new ArrayList<>(snapshots);
        closeables.addAll(consumers.values()); Collections.reverse(closeables);
        Exception failure = null;
        for (AutoCloseable closeable : closeables) {
            try { closeable.close(); } catch (Exception e) { if (failure == null) failure = e; else failure.addSuppressed(e); }
        }
        if (failure != null) throw failure;
    }
}

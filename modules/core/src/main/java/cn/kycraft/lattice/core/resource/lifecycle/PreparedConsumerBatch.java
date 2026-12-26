package cn.kycraft.lattice.core.resource.lifecycle;

/**
 * One entry point's prepared value and its publication, retirement and disposal hooks.
 * The coordinator owns a completed batch; a replacement that is abandoned can reach
 * {@link #close()} directly.
 */
public interface PreparedConsumerBatch extends AutoCloseable {
    /**
     * Exposes the value returned to a caller of {@link ResourceGeneration.Lease#consumer(String)}.
     *
     * @return this consumer's value, with the concrete type and lifecycle defined by the consumer
     */
    Object value();
    /**
     * Runs on the publication executor after preparation and before the replacement becomes
     * current. The default leaves the prepared value unchanged.
     *
     * @throws Exception if activation fails and the replacement must be discarded
     */
    default void publish() throws Exception {}
    /**
     * Revokes new consumer operations when the owning publication retires. Existing leases
     * can keep the underlying resources alive until final disposal; the default has no work to do.
     */
    default void retire() {}
    /**
     * Releases prepared resources, including for abandoned replacements. Do not assume publication
     * or retirement ran first. Closing does not roll back Minecraft side effects that already
     * occurred.
     *
     * @throws Exception if resource release fails
     */
    @Override void close() throws Exception;
}

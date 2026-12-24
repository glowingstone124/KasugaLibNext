package cn.kycraft.lattice.core.vfs;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.io.InputStream;

/**
 * Accumulates filesystem mutations for an explicit commit. Operations use paths
 * in the originating filesystem's namespace. Built-in writable backends apply a
 * validated batch and report its changes together; closing an uncommitted batch
 * rolls it back.
 */
public interface VfsWriteTransaction extends AutoCloseable {
    /**
     * Supplies the bytes for a streamed write. The transaction takes ownership of
     * each stream it opens, so the supplier should return a fresh readable stream.
     */
    @FunctionalInterface
    interface ContentSource {
        /**
         * Opens the source content for a staged write.
         *
         * @return a newly opened stream owned and closed by the transaction
         * @throws IOException if the content cannot be opened
         */
        InputStream open() throws IOException;
    }
    /**
     * Stages a complete replacement of a file. The built-in staging transactions
     * copy the supplied array when this method is called.
     *
     * @param path destination file path
     * @param content bytes to stage
     * @return this transaction for additional operations
     */
    VfsWriteTransaction putBytes(VfsPath path, byte[] content);

    /**
     * Stages file contents from a stream supplier. The interface default reads and
     * closes the stream immediately, then calls {@link #putBytes}; the built-in
     * staging transactions retain the supplier for later materialization. Keep the
     * source readable until that point.
     *
     * @param path destination file path
     * @param source supplier of an owned input stream
     * @return this transaction for additional operations
     * @throws IOException if reading or closing an eagerly staged source fails
     */
    default VfsWriteTransaction putStream(VfsPath path, ContentSource source) throws IOException {
        try (InputStream input = source.open()) { return putBytes(path, input.readAllBytes()); }
    }

    /**
     * Identifies the reservation used to coordinate participants. Transactions that
     * reserve the same underlying backend can return that shared identity. The
     * interface default uses the transaction object itself.
     *
     * @return reservation identity, compared by object identity by the coordinator
     */
    default Object coordinationKey() { return this; }

    /**
     * Materializes pending input before backend reservations are acquired. The
     * default has no work to perform. Built-in streaming backends retain already
     * staged input for repeated staging calls while the transaction is active.
     *
     * @throws IOException if a pending input cannot be staged
     */
    default void stage() throws IOException {}

    /**
     * Encodes the text as UTF-8 and stages it with {@link #putBytes}.
     *
     * @param path destination file path
     * @param content text to encode
     * @return this transaction for additional operations
     */
    default VfsWriteTransaction putString(VfsPath path, String content) {
        return putBytes(path, content.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Stages creation of a directory and its missing parents.
     *
     * @param dir logical directory path
     * @return this transaction for additional operations
     */
    VfsWriteTransaction mkdirs(VfsPath dir);

    /**
     * Stages removal of the named file or directory.
     *
     * @param path logical path to remove
     * @return this transaction for additional operations
     */
    VfsWriteTransaction delete(VfsPath path);

    /**
     * Stages a move within the originating filesystem's namespace.
     *
     * @param from source file or directory
     * @param to destination path
     * @return this transaction for additional operations
     */
    VfsWriteTransaction move(VfsPath from, VfsPath to);

    /**
     * Commits the staged operations and returns the associated change event. An
     * empty batch can return an event with an empty change list.
     *
     * @return event describing the completed batch
     * @throws IOException if validation, preparation or application fails
     */
    VfsChangeEvent commit() throws IOException;

    /**
     * Reserves backend state for a coordinated, reversible commit. A coordinator
     * stages all inputs before preparing participants, applies every participant,
     * and releases reservations before publishing notifications. Backends supporting
     * this protocol return a handle confined to the preparing thread.
     *
     * @return prepared participant for applying, releasing or rolling back the batch
     * @throws VfsException if the backend uses the default unsupported implementation
     * @throws IOException if the backend cannot prepare the transaction
     */
    default VfsPreparedTransaction prepare() throws IOException {
        throw new VfsException("This backend does not support coordinated transactions");
    }

    /**
     * Discards an unfinished batch and releases its staged resources. For the
     * built-in writable backends this leaves an already committed batch intact.
     */
    void rollback();

    /**
     * Ends this transaction. An unfinished built-in transaction is rolled back;
     * call {@link #commit()} explicitly to publish its changes.
     */
    @Override
    void close();
}

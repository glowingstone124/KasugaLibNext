package cn.kycraft.lattice.core.vfs;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

/**
 * Provides path-based access to files and directories in one logical namespace.
 * A backend can expose memory, a local directory or an archive; mount tables can
 * combine backends under different prefixes. Use {@link #beginTransaction()} for a
 * batch of changes and {@link #watch} to observe published changes.
 */
public interface VirtualFileSystem extends AutoCloseable {
    /**
     * Identifies the underlying source in metadata and change notifications.
     *
     * @return stable source identifier
     */
    String sourceId();

    /**
     * Reports the read-only state of this view. On a mount table the ability to
     * write a particular path also depends on the backend selected for that path.
     *
     * @return true if this view is read-only
     */
    boolean isReadOnly();

    /**
     * Tests whether the path denotes a node in this logical namespace.
     *
     * @param path logical path to look up
     * @return true if the node exists
     */
    boolean exists(VfsPath path);

    /**
     * Tests the kind returned by {@link #stat}; an I/O lookup failure yields false.
     *
     * @param path logical path to look up
     * @return true if the node can be identified as a regular file
     */
    default boolean isRegularFile(VfsPath path) {
        try {
            return stat(path).isFile();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Tests the kind returned by {@link #stat}; an I/O lookup failure yields false.
     *
     * @param path logical path to look up
     * @return true if the node can be identified as a directory
     */
    default boolean isDirectory(VfsPath path) {
        try {
            return stat(path).isDirectory();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Reads node metadata. A missing node is represented by
     * {@link VfsNodeStat#missing(VfsPath)}. Ordinary lookup can leave the optional
     * file fingerprint empty; request it with {@link #statWithHash} when needed.
     *
     * @param path logical path to look up
     * @return snapshot for the requested path
     * @throws IOException if metadata cannot be read
     */
    VfsNodeStat stat(VfsPath path) throws IOException;

    /**
     * Requests a file's SHA-256 fingerprint together with its metadata. The default
     * returns the original stat for a non-file or an already fingerprinted file;
     * otherwise it reads and closes a stream to compute the digest and retains the
     * size and modification time from the original stat.
     *
     * @param path logical path to inspect
     * @return metadata with a content fingerprint for a regular file, or the non-file stat
     * @throws IOException if metadata or content cannot be read
     */
    default VfsNodeStat statWithHash(VfsPath path) throws IOException {
        VfsNodeStat stat = stat(path);
        if (!stat.isFile() || stat.sha256().isPresent()) return stat;
        try (InputStream input = openRead(path)) {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[64 * 1024];
            for (int count; (count = input.read(buffer)) != -1;) if (count > 0) digest.update(buffer, 0, count);
            return VfsNodeStat.file(path, stat.size(), stat.lastModifiedMillis(),
                    Optional.of(java.util.HexFormat.of().formatHex(digest.digest())));
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    /**
     * Opens an input stream for a regular file. The caller owns and closes it.
     *
     * @param path logical file path
     * @return stream positioned at the start of the file
     * @throws IOException if the file cannot be opened for reading
     */
    InputStream openRead(VfsPath path) throws IOException;

    /**
     * Reads the full file into memory and closes its input stream.
     *
     * @param path logical file path
     * @return the file bytes
     * @throws IOException if the file cannot be opened, read or closed
     */
    default byte[] readBytes(VfsPath path) throws IOException {
        try (InputStream in = openRead(path)) {
            return in.readAllBytes();
        }
    }

    /**
     * Reads all bytes of a file and decodes them as UTF-8.
     *
     * @param path logical text-file path
     * @return decoded text
     * @throws IOException if the file cannot be read
     */
    default String readString(VfsPath path) throws IOException {
        return new String(readBytes(path), StandardCharsets.UTF_8);
    }

    /**
     * Lists the names directly inside a directory; use {@link VfsPath#resolve(String)}
     * to turn a returned name into a path under the directory.
     *
     * @param dir logical directory path
     * @return immediate child names
     * @throws IOException if the directory cannot be listed
     */
    List<String> list(VfsPath dir) throws IOException;

    /**
     * Enumerates regular file paths at or below a logical prefix. Results are paths
     * in this filesystem's namespace, not names relative to the prefix. A prefix that
     * itself denotes a regular file can appear in the result.
     *
     * @param prefix file or directory at which to start
     * @return file paths reached under the prefix
     * @throws IOException if a backend cannot enumerate the requested subtree
     */
    List<VfsPath> walk(VfsPath prefix) throws IOException;

    /**
     * Writes the complete file contents, replacing previous contents at the path.
     *
     * @param path destination file path
     * @param content bytes to write
     * @throws IOException if the destination does not accept the write or storage fails
     */
    void writeBytes(VfsPath path, byte[] content) throws IOException;

    /**
     * Encodes the text as UTF-8 and writes it with {@link #writeBytes}.
     *
     * @param path destination file path
     * @param content text to encode
     * @throws IOException if the encoded bytes cannot be written
     */
    default void writeString(VfsPath path, String content) throws IOException {
        writeBytes(path, content.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Opens a stream for replacing file contents. Close the returned stream to
     * finish the write; built-in memory and directory backends publish staged
     * stream content on successful close.
     *
     * @param path destination file path
     * @return caller-owned output stream
     * @throws IOException if the destination cannot be opened for writing
     */
    OutputStream openWrite(VfsPath path) throws IOException;

    /**
     * Creates the named directory and any missing ancestors.
     *
     * @param dir logical directory to create
     * @throws IOException if the requested directory cannot be created
     */
    void mkdirs(VfsPath dir) throws IOException;

    /**
     * Removes the named file or directory.
     *
     * @param path logical path to delete
     * @return true if a node was removed, false if there was no node to remove
     * @throws IOException if deletion is rejected or fails
     */
    boolean delete(VfsPath path) throws IOException;

    /**
     * Moves the named file or directory to a new logical location. The selected
     * backend or mount table determines how the move is performed.
     *
     * @param from existing source path
     * @param to destination path
     * @throws IOException if the source or destination cannot take part in the move
     */
    void move(VfsPath from, VfsPath to) throws IOException;

    /**
     * Starts a batch that accumulates changes for a later commit. Use the returned
     * transaction in a try-with-resources block; commit it explicitly to publish the work.
     *
     * @return a new write transaction
     * @throws IOException if this filesystem cannot start a writable transaction
     */
    VfsWriteTransaction beginTransaction() throws IOException;

    /**
     * Subscribes a listener to changes affecting a path or its descendants.
     * The built-in dispatcher delivers the complete event when any entry matches
     * the prefix. Close the returned subscription to stop receiving notifications.
     *
     * @param prefix logical subtree to observe
     * @param listener recipient for matching change events
     * @return subscription handle
     */
    VfsSubscription watch(VfsPath prefix, VfsWatchListener listener);

    /**
     * Watches from {@link VfsPath#ROOT}, including every subtree.
     *
     * @param listener recipient for matching change events
     * @return subscription handle to close when observation is complete
     */
    default VfsSubscription watchAll(VfsWatchListener listener) {
        return watch(VfsPath.ROOT, listener);
    }

    /**
     * Asks a backend to detect external changes since its last observation. A
     * backend with no external-change source returns an empty result.
     *
     * @return detected change event, or empty when there is none
     * @throws IOException if the external source cannot be inspected
     */
    Optional<VfsChangeEvent> pollExternalChanges() throws IOException;

    /**
     * Releases resources owned by this filesystem view. A borrowed view and a
     * mount with ownership of its backend can have different close behavior.
     *
     * @throws IOException if owned resources cannot be closed
     */
    @Override
    void close() throws IOException;
}

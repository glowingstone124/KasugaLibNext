package cn.kycraft.lattice.core.resource.source;

import cn.kycraft.lattice.core.resource.identity.ResourcePaths;
import cn.kycraft.lattice.core.resource.identity.ResourceUri;
import cn.kycraft.lattice.core.resource.view.ResourceDescriptor;
import cn.kycraft.lattice.core.resource.view.ResourceTypeDetector;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Immutable captured bytes. Large files are spooled; leases outlive retirement of their owner.
 * File identity and metadata are captured at construction time. Closing the snapshot retires
 * the owner; existing leases and streams can keep the captured bytes alive.
 */
public final class ResourceSnapshot implements AutoCloseable {
    private final Map<ResourceUri, LocatedResourceFile> files = new TreeMap<>();
    private final List<Path> spoolFiles = new ArrayList<>();
    private int references = 1;
    private boolean retired;

    private ResourceSnapshot() {}

    /**
     * Lists captured entries in their canonical URI order, not pack rank or insertion order.
     * Listing metadata does not acquire a lease for reading bytes.
     *
     * @return an unmodifiable list of the captured file handles
     */
    public List<LocatedResourceFile> files() { return List.copyOf(files.values()); }

    /**
     * Retains this snapshot for reads until the returned lease is closed. A lease obtained
     * before owner retirement can still open streams afterward.
     *
     * @return a new lease on this snapshot
     * @throws IllegalStateException if the owner has retired
     */
    public synchronized ResourceLease lease() {
        if (retired) throw new IllegalStateException("STALE_REFERENCE: snapshot retired");
        references++;
        return new ResourceLease(this);
    }

    private synchronized void retain(ResourceLease existing) {
        existing.requireOpen(this);
        references++;
    }

    private synchronized void release() throws IOException {
        if (--references == 0) {
            for (LocatedResourceFile file : files.values()) file.memory = null;
            IOException failure = null;
            for (Path file : spoolFiles) {
                try { Files.deleteIfExists(file); }
                catch (IOException e) { if (failure == null) failure = e; else failure.addSuppressed(e); }
            }
            if (failure != null) throw failure;
        }
    }

    /**
     * Retires the owner and releases its reference once. New owner leases can no longer be
     * acquired; captured storage is released when the last stream or lease also closes.
     *
     * @throws IOException if releasing the last reference cannot remove temporary storage
     */
    @Override public synchronized void close() throws IOException {
        if (!retired) { retired = true; release(); }
    }

    /**
     * A retained reference to one snapshot. Close it after use; opening a stream under a
     * live lease gives the stream its own reference.
     */
    public static final class ResourceLease implements AutoCloseable {
        private final ResourceSnapshot owner;
        private final AtomicBoolean closed = new AtomicBoolean();
        private ResourceLease(ResourceSnapshot owner) { this.owner = owner; }
        private void requireOpen(ResourceSnapshot expected) {
            if (owner != expected || closed.get()) throw new IllegalStateException("STALE_REFERENCE: closed or foreign lease");
        }
        /**
         * Releases this lease once. Already-open streams retain their own references.
         *
         * @throws IOException if releasing the last reference cannot remove temporary storage
         */
        @Override public void close() throws IOException { if (closed.compareAndSet(false, true)) owner.release(); }
    }

    /**
     * One captured file handle with provider metadata. Keeping the handle itself does not
     * keep its bytes available after the snapshot retires.
     */
    public static final class LocatedResourceFile {
        private final ResourceSnapshot owner;
        private final ResourceDescriptor descriptor;
        private byte[] memory;
        private final Path spool;
        private LocatedResourceFile(ResourceSnapshot owner, ResourceDescriptor descriptor, byte[] memory, Path spool) {
            this.owner = owner; this.descriptor = descriptor; this.memory = memory; this.spool = spool;
        }
        /**
         * Returns metadata recorded for these bytes, without opening a stream.
         *
         * @return the stored resource descriptor
         */
        public ResourceDescriptor descriptor() { return descriptor; }
        /**
         * Acquires a new lease from this file's owning snapshot.
         *
         * @return a fresh lease on the owner
         * @throws IllegalStateException if the snapshot has retired
         */
        public ResourceLease lease() { return owner.lease(); }
        /**
         * Opens captured bytes under a newly acquired owner lease. Close the stream when done.
         *
         * @return an independent stream that retains the captured data until closed
         * @throws IOException if the captured content cannot be opened
         * @throws IllegalStateException if the owner has retired
         */
        public InputStream open() throws IOException {
            try (ResourceLease lease = lease()) { return open(lease); }
        }
        /**
         * Opens captured bytes using an existing open lease from this snapshot, even after
         * owner retirement. The stream obtains its own reference; it does not consume the lease.
         *
         * @param lease open lease from the same snapshot
         * @return a stream the caller must close
         * @throws IOException if the captured content cannot be opened
         * @throws IllegalStateException if the lease is closed or belongs to another snapshot
         */
        public InputStream open(ResourceLease lease) throws IOException {
            owner.retain(lease);
            try {
                InputStream stream = memory == null ? Files.newInputStream(spool) : new ByteArrayInputStream(memory);
                return new FilterInputStream(stream) {
                    private boolean closed;
                    @Override public void close() throws IOException {
                        if (!closed) {
                            closed = true;
                            try { super.close(); } finally { owner.release(); }
                        }
                    }
                };
            } catch (IOException | RuntimeException e) { owner.release(); throw e; }
        }
        /**
         * Reads all captured bytes through a newly opened stream and closes that stream.
         *
         * @return a new byte array containing the file contents
         * @throws IOException if the content cannot be opened or read
         * @throws IllegalStateException if the owner has retired
         */
        public byte[] readBytes() throws IOException { try (InputStream stream = open()) { return stream.readAllBytes(); } }
    }

    /**
     * Supplies the input stream consumed and closed by a snapshot builder.
     */
    @FunctionalInterface public interface Opener {
        /**
         * Opens a stream for one capture operation.
         *
         * @return the content stream to be consumed by the builder
         * @throws IOException if the content cannot be opened
         */
        InputStream open() throws IOException;
    }

    /**
     * Captures file content and computes descriptors under an input policy. Close an
     * unfinished builder to release its snapshot; after build, the caller owns the snapshot.
     */
    public static final class Builder implements AutoCloseable {
        /** Invalid captured input; host/temp/open failures remain ordinary IOException. */
        public static final class ValidationException extends IOException {
            /**
             * Creates a validation failure for captured input.
             *
             * @param message description of the rejected capture
             */
            public ValidationException(String message) {
                super(message);
            }
        }

        private final ResourceSnapshot snapshot = new ResourceSnapshot();
        private final ResourceSourceDescriptor source;
        private final InputPolicy policy;
        private final NavigableSet<String> logicalPaths = new TreeSet<>();
        private long total;
        private boolean built;
        /**
         * Creates a builder for one provider source with the supplied capture limits.
         *
         * @param source provider identity, origin and rank used in descriptors
         * @param policy file count, size and in-memory capture limits
         */
        public Builder(ResourceSourceDescriptor source, InputPolicy policy) { this.source = source; this.policy = policy; }

        /**
         * Captures a file under this builder's source/root with inferred type metadata. The
         * provided opener supplies the content stream and the builder closes it.
         *
         * @param path provider-relative file path
         * @param logicalPath logical lookup path in the snapshot
         * @param opener supplies the bytes to capture
         * @throws IOException if capture fails, including a validation or I/O error
         */
        public void add(String path, String logicalPath, Opener opener) throws IOException {
            add(ResourceUri.file(source.sourceId(), source.rootId(), path), logicalPath,
                    "", "", Set.of(), opener);
        }

        /**
         * Preserve source metadata and concrete child identity when an adapter adds derived outputs.
         * Bytes are read into this builder under its policy. The source entry must have matching
         * owner, source and root identifiers.
         *
         * @param original file to recapture, preserving its type evidence and tags
         * @throws IllegalArgumentException if the provider identity is incompatible
         * @throws IOException if recapture fails
         */
        public void copy(LocatedResourceFile original) throws IOException {
            ResourceDescriptor before = original.descriptor();
            if (!source.ownerId().equals(before.source().ownerId()) || !source.sourceId().equals(before.uri().sourceId())
                    || !source.rootId().equals(before.uri().rootId())) throw new IllegalArgumentException("Cannot copy a foreign provider into this snapshot");
            add(before.uri(), before.logicalPath(), before.type(), before.subtype(), before.tags(), original::open);
            LocatedResourceFile captured = snapshot.files.get(before.uri());
            ResourceDescriptor after = captured.descriptor();
            var retained = new ResourceDescriptor(after.uri(), after.source(), after.logicalPath(), before.type(), before.subtype(),
                    before.typeEvidence(), before.tags(), after.revision(), after.size());
            snapshot.files.put(after.uri(), new LocatedResourceFile(snapshot, retained, captured.memory, captured.spool));
        }

        /**
         * Captures a concrete file or child. An empty type requests detection; a supplied type
         * uses the supplied subtype and declared type evidence. Child entries retain the builder
         * source identifiers and rank with derived origin.
         *
         * @param uri concrete identity for this entry
         * @param logicalPath the logical path used for catalog lookup
         * @param type declared type, or empty to detect from the provider path and captured header
         * @param subtype subtype used with a declared type
         * @param tags tags to publish in the descriptor
         * @param opener supplies the stream consumed and closed by the builder
         * @throws IOException if capture fails, including a validation or I/O error
         * @throws IllegalStateException if the snapshot has already been built
         */
        public void add(ResourceUri uri, String logicalPath, String type, String subtype, Set<String> tags, Opener opener) throws IOException {
            if (built) throw new IllegalStateException("Snapshot already built");
            ResourcePaths.path(logicalPath, false);
            if (snapshot.files.containsKey(uri) || !logicalPaths.add(logicalPath))
                throw new ValidationException("DUPLICATE_ENTRY: " + logicalPath);
            for (int slash = logicalPath.indexOf('/'); slash >= 0; slash = logicalPath.indexOf('/', slash + 1)) {
                if (logicalPaths.contains(logicalPath.substring(0, slash)))
                    throw new ValidationException("DUPLICATE_ENTRY: file/directory conflict: " + logicalPath);
            }
            String child = logicalPaths.ceiling(logicalPath + "/");
            if (child != null && child.startsWith(logicalPath + "/"))
                throw new ValidationException("DUPLICATE_ENTRY: file/directory conflict");
            if (snapshot.files.size() >= policy.maxFiles())
                throw new ValidationException("LIMIT_EXCEEDED: file count");
            long maximum = ResourceDescriptor.extension(logicalPath).equals("json") ? policy.maxJsonBytes() : policy.maxFileBytes();
            ByteArrayOutputStream memory = new ByteArrayOutputStream();
            ByteArrayOutputStream header = new ByteArrayOutputStream(ResourceTypeDetector.HEADER_BYTES);
            Path spool = null;
            OutputStream output = memory;
            MessageDigest digest;
            try { digest = MessageDigest.getInstance("SHA-256"); }
            catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
            long size = 0;
            try (InputStream input = opener.open()) {
                byte[] buffer = new byte[64 * 1024];
                for (int count; (count = input.read(buffer)) != -1;) {
                    if (count == 0) continue;
                    header.write(buffer, 0, Math.min(count, ResourceTypeDetector.HEADER_BYTES - header.size()));
                    size += count; total += count;
                    if (size > maximum || total > policy.maxTotalBytes())
                        throw new ValidationException("LIMIT_EXCEEDED: captured bytes");
                    if (spool == null && size > policy.memoryThresholdBytes()) {
                        spool = Files.createTempFile("lattice-resource-", ".snapshot");
                        snapshot.spoolFiles.add(spool);
                        output = Files.newOutputStream(spool);
                        memory.writeTo(output);
                    }
                    output.write(buffer, 0, count); digest.update(buffer, 0, count);
                }
            } finally { output.close(); }
            var detected = ResourceTypeDetector.detect(uri.path(), header.toByteArray());
            if ((detected.subtype().equals("json") || type.equals("config") && subtype.equals("json")) && size > policy.maxJsonBytes())
                throw new ValidationException("LIMIT_EXCEEDED: JSON bytes");
            var provider = uri.childKey().isEmpty() ? source : new ResourceSourceDescriptor(source.ownerId(), source.sourceId(), source.rootId(),
                    source.rank(), ResourceSourceDescriptor.Origin.DERIVED);
            var descriptor = new ResourceDescriptor(uri, provider, logicalPath,
                    type.isEmpty() ? detected.type() : type, type.isEmpty() ? detected.subtype() : subtype,
                    type.isEmpty() ? detected.evidence() : ResourceTypeDetector.Evidence.DECLARED, tags,
                    HexFormat.of().formatHex(digest.digest()), size);
            snapshot.files.put(uri, new LocatedResourceFile(snapshot, descriptor, spool == null ? memory.toByteArray() : null, spool));
        }

        /**
         * Hands the captured snapshot to the caller. Closing the builder afterward does not
         * release the returned snapshot.
         *
         * @return the completed snapshot, to be closed by the caller
         * @throws IllegalStateException if build has already returned the snapshot
         */
        public ResourceSnapshot build() { if (built) throw new IllegalStateException("Already built"); built = true; return snapshot; }
        /**
         * Copies the logical paths recorded so far by this builder.
         *
         * @return an unmodifiable set of the recorded paths
         */
        public Set<String> logicalPaths() { return Set.copyOf(logicalPaths); }
        /**
         * Releases an unbuilt snapshot; does nothing after ownership has passed to the caller.
         *
         * @throws IOException if temporary storage cannot be released
         */
        @Override public void close() throws IOException { if (!built) snapshot.close(); }
    }
}

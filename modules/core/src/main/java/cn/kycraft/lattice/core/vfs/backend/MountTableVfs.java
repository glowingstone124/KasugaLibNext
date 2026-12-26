package cn.kycraft.lattice.core.vfs.backend;

import cn.kycraft.lattice.core.vfs.*;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Unix-style unified mount-table {@link VirtualFileSystem} routing operations by longest-prefix
 * mount point match, synthesizing virtual ancestor directories, and remapping watch events.
 */
public final class MountTableVfs implements VirtualFileSystem {

    /**
     * Describes how a virtual path is routed into the selected backend.
     *
     * @param mountPoint the backend's location in the unified namespace
     * @param backend the mounted file system
     * @param relativePath the path inside that file system, or its root for the mount point itself
     */
    public record MountResolution(VfsPath mountPoint, VirtualFileSystem backend, VfsPath relativePath) {
    }

    private final String sourceId;
    private final ConcurrentHashMap<String, MountEntry> mounts = new ConcurrentHashMap<>();
    private final VfsEventDispatcher dispatcher = new VfsEventDispatcher();
    private final ThreadLocal<List<VfsChangeEvent.EntryChange>> transactionChanges = new ThreadLocal<>();
    private volatile boolean closed = false;

    /**
     * Creates an empty mount table with a virtual root directory.
     *
     * @param sourceId the identifier reported by this file system and its watch events
     */
    public MountTableVfs(String sourceId) {
        this.sourceId = Objects.requireNonNull(sourceId, "sourceId");
    }

    /**
     * Mounts a backend while leaving its ownership with the caller.
     *
     * @param mountPoint the path to map to the backend's root
     * @param backend the file system to mount
     * @return a subscription that unmounts this binding when closed
     * @throws IllegalStateException if the table is closed or the mount point is occupied
     * @throws IllegalArgumentException if the backend is this table
     */
    public VfsSubscription mount(VfsPath mountPoint, VirtualFileSystem backend) {
        return mount(mountPoint, backend, false);
    }

    /**
     * Mounts a backend and forwards its watch events with the mount path prepended.
     * Nested mount points take precedence over their ancestors.
     *
     * @param mountPoint the path to map to the backend's root
     * @param backend the file system to mount
     * @param closeBackendOnUnmount whether removal also attempts to close the backend
     * @return a subscription that unmounts this binding when closed
     * @throws IllegalStateException if the table is closed or the mount point is occupied
     * @throws IllegalArgumentException if the backend is this table
     */
    public VfsSubscription mount(VfsPath mountPoint, VirtualFileSystem backend, boolean closeBackendOnUnmount) {
        Objects.requireNonNull(mountPoint, "mountPoint");
        Objects.requireNonNull(backend, "backend");
        if (closed) {
            throw new IllegalStateException("MountTableVfs '" + sourceId + "' is closed");
        }
        if (backend == this) {
            throw new IllegalArgumentException("Cannot mount MountTableVfs onto itself");
        }

        AtomicBoolean inserted = new AtomicBoolean(false);
        MountEntry entry = mounts.computeIfAbsent(mountPoint.asString(), ignored -> {
            VfsPath mp = mountPoint;
            inserted.set(true);
            VfsSubscription forwardSub = backend.watchAll(event -> {
                List<VfsChangeEvent.EntryChange> prefixed = prefixChanges(mp, event.changes());
                List<VfsChangeEvent.EntryChange> pending = transactionChanges.get();
                if (pending != null && event.origin() == VfsChangeEvent.ChangeOrigin.INTERNAL_WRITE) pending.addAll(prefixed);
                else dispatcher.dispatch(sourceId, event.origin(), prefixed);
            });
            return new MountEntry(mp, backend, closeBackendOnUnmount, forwardSub);
        });

        if (!inserted.get()) {
            throw new IllegalStateException("Mount point already active: " + mountPoint);
        }

        dispatcher.dispatch(
                sourceId,
                VfsChangeEvent.ChangeOrigin.INTERNAL_WRITE,
                List.of(new VfsChangeEvent.EntryChange(
                        VfsChangeEvent.ChangeKind.CREATED,
                        mountPoint,
                        null,
                        VfsNodeStat.directory(mountPoint, System.currentTimeMillis())
                ))
        );

        return new MountHandle(entry);
    }

    /**
     * Removes the exact mount point, stops forwarding its events, and honors its close policy.
     * Any mounts at descendant paths remain active.
     *
     * @param mountPoint the mount point to remove
     * @return whether a binding was removed
     */
    public boolean unmount(VfsPath mountPoint) {
        Objects.requireNonNull(mountPoint, "mountPoint");
        MountEntry removed = mounts.remove(mountPoint.asString());
        return finishUnmount(removed);
    }

    private boolean unmount(MountEntry expected) {
        return mounts.remove(expected.mountPoint.asString(), expected) && finishUnmount(expected);
    }

    private boolean finishUnmount(MountEntry removed) {
        if (removed == null) {
            return false;
        }
        removed.closeForwarding();
        if (removed.closeBackendOnUnmount) {
            try {
                removed.backend.close();
            } catch (IOException ignored) {
                // Best-effort close on unmount
            }
        }
        dispatcher.dispatch(
                sourceId,
                VfsChangeEvent.ChangeOrigin.INTERNAL_WRITE,
                List.of(new VfsChangeEvent.EntryChange(
                        VfsChangeEvent.ChangeKind.DELETED,
                        removed.mountPoint,
                        null,
                        VfsNodeStat.missing(removed.mountPoint)
                ))
        );
        return true;
    }

    /**
     * Returns an immutable snapshot of the observed mount bindings. The values are the
     * original backend objects.
     *
     * @return mount points and their associated backends
     */
    public Map<VfsPath, VirtualFileSystem> mounts() {
        Map<VfsPath, VirtualFileSystem> snapshot = new TreeMap<>();
        for (MountEntry entry : mounts.values()) {
            snapshot.put(entry.mountPoint, entry.backend);
        }
        return Map.copyOf(snapshot);
    }

    /**
     * Finds the most specific mount point at or above the supplied path. Routing is
     * independent of whether the relative path exists in the selected backend.
     *
     * @param path the path in the unified namespace
     * @return the matching binding and backend-relative path, or empty if none matches
     */
    public Optional<MountResolution> resolveMount(VfsPath path) {
        Objects.requireNonNull(path, "path");
        String candidate = path.asString();
        while (true) {
            MountEntry entry = mounts.get(candidate);
            if (entry != null) return Optional.of(new MountResolution(entry.mountPoint, entry.backend, entry.mountPoint.relativize(path)));
            if (candidate.isEmpty()) return Optional.empty();
            int slash = candidate.lastIndexOf('/');
            candidate = slash < 0 ? "" : candidate.substring(0, slash);
        }
    }

    private boolean isVirtualAncestorDirectory(VfsPath path) {
        if (path.isRoot()) {
            return true;
        }
        for (MountEntry mounted : mounts.values()) {
            VfsPath mp = mounted.mountPoint;
            if (mp.startsWith(path) && !mp.equals(path)) {
                return true;
            }
        }
        return false;
    }

    private boolean isMountOrAncestor(VfsPath path) {
        for (MountEntry mounted : mounts.values()) {
            VfsPath mp = mounted.mountPoint;
            if (mp.startsWith(path)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public String sourceId() {
        return sourceId;
    }

    /**
     * Reports whether every mounted backend is read-only. An empty table is read-only.
     *
     * @return whether the table has no writable mounts
     */
    @Override
    public boolean isReadOnly() {
        return mounts.values().stream().allMatch(e -> e.backend.isReadOnly());
    }

    /**
     * Checks the selected backend, then recognizes the virtual root and ancestors of mounts.
     *
     * @param path the path in the unified namespace
     * @return whether the path exists as a backend entry or a synthetic directory
     */
    @Override
    public boolean exists(VfsPath path) {
        Objects.requireNonNull(path, "path");
        Optional<MountResolution> res = resolveMount(path);
        if (res.isPresent() && res.get().backend().exists(res.get().relativePath())) {
            return true;
        }
        return isVirtualAncestorDirectory(path);
    }

    /**
     * Reads metadata from the most specific backend and remaps its path to the unified
     * namespace. If no backend entry exists, returns metadata for a synthetic directory
     * or a missing entry.
     *
     * @param path the path in the unified namespace
     * @return metadata using the requested virtual path
     * @throws IOException if the backend cannot read metadata
     */
    @Override
    public VfsNodeStat stat(VfsPath path) throws IOException {
        Objects.requireNonNull(path, "path");
        Optional<MountResolution> res = resolveMount(path);
        if (res.isPresent()) {
            MountResolution r = res.get();
            VfsNodeStat backendStat = r.backend().stat(r.relativePath());
            if (backendStat.exists()) {
                return new VfsNodeStat(
                        path,
                        backendStat.kind(),
                        backendStat.size(),
                        backendStat.lastModifiedMillis(),
                        backendStat.sha256()
                );
            }
        }
        if (isVirtualAncestorDirectory(path)) {
            return VfsNodeStat.directory(path, 0L);
        }
        return VfsNodeStat.missing(path);
    }

    /**
     * Queries the selected backend for metadata with a hash. An absent backend or
     * missing entry is resolved by {@link #stat(VfsPath)}.
     *
     * @param path the path in the unified namespace
     * @return remapped metadata, including a hash when supplied by the backend
     * @throws IOException if the backend cannot read or hash the entry
     */
    @Override
    public VfsNodeStat statWithHash(VfsPath path) throws IOException {
        Optional<MountResolution> resolution = resolveMount(path);
        if (resolution.isEmpty()) return stat(path);
        var r = resolution.get();
        VfsNodeStat snapshot = r.backend().statWithHash(r.relativePath());
        if (!snapshot.exists()) return stat(path);
        return new VfsNodeStat(path, snapshot.kind(), snapshot.size(), snapshot.lastModifiedMillis(), snapshot.sha256());
    }

    /**
     * Opens the existing entry in the selected backend for reading. Close the returned
     * stream after use.
     *
     * @param path the path in the unified namespace
     * @return the backend's input stream
     * @throws VfsException if the path is a synthetic directory without a backend entry
     * @throws NoSuchFileException if the path has no entry or synthetic directory
     * @throws IOException if the backend cannot open the entry
     */
    @Override
    public InputStream openRead(VfsPath path) throws IOException {
        Objects.requireNonNull(path, "path");
        Optional<MountResolution> res = resolveMount(path);
        if (res.isPresent() && res.get().backend().exists(res.get().relativePath())) {
            return res.get().backend().openRead(res.get().relativePath());
        }
        if (isVirtualAncestorDirectory(path)) {
            throw new VfsException("Cannot open virtual directory for reading: " + path);
        }
        throw new NoSuchFileException(path.toString());
    }

    /**
     * Combines immediate backend children with names leading to descendant mounts.
     *
     * @param dir the directory in the unified namespace
     * @return an immutable, sorted list of distinct child names
     * @throws NoSuchFileException if the path is neither the root, a backend directory,
     *         nor an ancestor of any mount
     * @throws IOException if the backend cannot list its children
     */
    @Override
    public List<String> list(VfsPath dir) throws IOException {
        Objects.requireNonNull(dir, "dir");
        TreeSet<String> children = new TreeSet<>();
        boolean matchedDir = dir.isRoot();

        Optional<MountResolution> res = resolveMount(dir);
        if (res.isPresent()) {
            MountResolution r = res.get();
            if (r.backend().isDirectory(r.relativePath())) {
                matchedDir = true;
                children.addAll(r.backend().list(r.relativePath()));
            }
        }

        int childDepthIndex = dir.segmentCount();
        for (MountEntry mounted : mounts.values()) {
            VfsPath mp = mounted.mountPoint;
            if (mp.startsWith(dir) && !mp.equals(dir)) {
                matchedDir = true;
                children.add(mp.segments().get(childDepthIndex));
            }
        }

        if (!matchedDir) {
            throw new NoSuchFileException(dir.toString());
        }
        return List.copyOf(children);
    }

    /**
     * Walks relevant backends and returns their visible paths. Entries shadowed by
     * a more specific mount are omitted even if the more specific backend has no
     * entry at the same path.
     *
     * @param prefix the subtree in the unified namespace
     * @return an immutable, sorted list of distinct visible paths
     * @throws IOException if a backend cannot walk its subtree
     */
    @Override
    public List<VfsPath> walk(VfsPath prefix) throws IOException {
        Objects.requireNonNull(prefix, "prefix");
        TreeSet<VfsPath> result = new TreeSet<>();
        for (MountEntry entry : mounts.values()) {
            VfsPath mp = entry.mountPoint;
            VfsPath backendPrefix;
            if (prefix.startsWith(mp)) {
                backendPrefix = mp.relativize(prefix);
            } else if (mp.startsWith(prefix)) {
                backendPrefix = VfsPath.ROOT;
            } else {
                continue;
            }
            for (VfsPath relFile : entry.backend.walk(backendPrefix)) {
                VfsPath fullPath = mp.resolve(relFile);
                Optional<MountResolution> owner = resolveMount(fullPath);
                if (owner.isPresent() && owner.get().mountPoint().equals(mp)) {
                    result.add(fullPath);
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Writes bytes to the most specific writable mount.
     * @param path the destination in the unified namespace
     * @param content the bytes to write
     * @throws IOException if the mount cannot accept the write
     */
    @Override
    public void writeBytes(VfsPath path, byte[] content) throws IOException {
        MountResolution res = requireWritableMount(path);
        res.backend().writeBytes(res.relativePath(), content);
    }

    /**
     * Opens a write stream on the most specific writable mount. The caller closes it.
     * @param path the destination in the unified namespace
     * @return the stream supplied by the backend
     * @throws IOException if the mount cannot open a write stream
     */
    @Override
    public OutputStream openWrite(VfsPath path) throws IOException {
        MountResolution res = requireWritableMount(path);
        return res.backend().openWrite(res.relativePath());
    }

    /**
     * Creates directories in the selected writable backend.
     * @param dir the directory in the unified namespace
     * @throws IOException if the mount cannot create the directory
     */
    @Override
    public void mkdirs(VfsPath dir) throws IOException {
        MountResolution res = requireWritableMount(dir);
        res.backend().mkdirs(res.relativePath());
    }

    /**
     * Deletes an entry from the selected writable backend. Active mount points and
     * their ancestor directories are protected from deletion.
     * @param path the entry to delete
     * @return whether the backend removed an entry
     * @throws IOException if the path is protected or the mount cannot delete it
     */
    @Override
    public boolean delete(VfsPath path) throws IOException {
        Objects.requireNonNull(path, "path");
        if (isMountOrAncestor(path)) {
            throw new VfsException("Cannot delete active mount point or its ancestor: " + path);
        }
        MountResolution res = requireWritableMount(path);
        return res.backend().delete(res.relativePath());
    }

    /**
     * Moves an entry between writable paths, preserving active mount points and their
     * ancestors. Within one backend the operation delegates directly; across backends
     * it stages a copy followed by deletion in a write transaction.
     * @param from the source path
     * @param to the destination path
     * @throws IOException if either path is protected or the move cannot be applied
     */
    @Override
    public void move(VfsPath from, VfsPath to) throws IOException {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (isMountOrAncestor(from) || isMountOrAncestor(to)) {
            throw new VfsException("Cannot move an active mount point or its ancestor: " + from + " -> " + to);
        }
        MountResolution fromRes = requireWritableMount(from);
        MountResolution toRes = requireWritableMount(to);
        if (fromRes.backend() == toRes.backend()) {
            fromRes.backend().move(fromRes.relativePath(), toRes.relativePath());
            return;
        }
        try (VfsWriteTransaction tx = beginTransaction()) {
            tx.move(from, to).commit();
        }
    }

    /**
     * Creates a staged transaction that validates writable mount targets before
     * applying changes. Close the transaction when finished.
     * @return the new staged transaction
     * @throws IOException if the mount table is closed
     */
    @Override
    public VfsWriteTransaction beginTransaction() throws IOException {
        if (closed) {
            throw new VfsException("MountTableVfs '" + sourceId + "' is closed");
        }
        return new MountTableTransaction();
    }

    /**
     * Subscribes to events under a prefix in the unified namespace. Backend events
     * are forwarded with their mount path prepended.
     * @param prefix the virtual path prefix to watch
     * @param listener the recipient of matching changes
     * @return a subscription to close when watching is finished
     */
    @Override
    public VfsSubscription watch(VfsPath prefix, VfsWatchListener listener) {
        return dispatcher.register(prefix, listener);
    }

    /**
     * Polls mounted backends and summarizes changes with their virtual paths.
     * Watchers receive individual backend events through the existing subscriptions.
     * @return a combined event, or empty if no changes are reported or the table is closed
     * @throws IOException if a backend cannot poll
     */
    @Override
    public Optional<VfsChangeEvent> pollExternalChanges() throws IOException {
        if (closed) {
            return Optional.empty();
        }
        List<VfsChangeEvent.EntryChange> combined = new ArrayList<>();
        for (MountEntry entry : mounts.values()) {
            // Backend.pollExternalChanges() already fires entry.forwardSub into our dispatcher
            Optional<VfsChangeEvent> subEvent = entry.backend.pollExternalChanges();
            subEvent.ifPresent(ev -> combined.addAll(prefixChanges(entry.mountPoint, ev.changes())));
        }
        if (combined.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new VfsChangeEvent(
                sourceId,
                VfsChangeEvent.ChangeOrigin.EXTERNAL_DISK,
                0L,
                System.currentTimeMillis(),
                combined
        ));
    }

    /**
     * Closes the mount table and releases watches. Backends marked for closure
     * when unmounted are closed; other backends remain owned by their callers.
     * @throws IOException if closing a backend fails
     */
    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        closed = true;
        List<MountEntry> entries = new ArrayList<>(mounts.values());
        mounts.clear();
        for (MountEntry entry : entries) {
            entry.closeForwarding();
            if (entry.closeBackendOnUnmount) {
                entry.backend.close();
            }
        }
        dispatcher.closeAll();
    }

    private MountResolution requireWritableMount(VfsPath path) throws VfsException {
        Objects.requireNonNull(path, "path");
        if (closed) {
            throw new VfsException("MountTableVfs '" + sourceId + "' is closed");
        }
        MountResolution res = resolveMount(path)
                .orElseThrow(() -> new VfsReadOnlyException("No mount covers VFS path: " + path));
        if (res.backend().isReadOnly()) {
            throw new VfsReadOnlyException("Mounted backend at '" + res.mountPoint() + "' is read-only for path: " + path);
        }
        return res;
    }

    private static List<VfsChangeEvent.EntryChange> prefixChanges(
            VfsPath mountPoint,
            List<VfsChangeEvent.EntryChange> backendChanges
    ) {
        List<VfsChangeEvent.EntryChange> prefixed = new ArrayList<>(backendChanges.size());
        for (VfsChangeEvent.EntryChange change : backendChanges) {
            VfsPath fullPath = mountPoint.resolve(change.path());
            VfsPath fullPrev = change.previousPath() == null ? null : mountPoint.resolve(change.previousPath());
            VfsNodeStat stat = change.stat() == null ? null : new VfsNodeStat(
                    fullPath,
                    change.stat().kind(),
                    change.stat().size(),
                    change.stat().lastModifiedMillis(),
                    change.stat().sha256()
            );
            prefixed.add(new VfsChangeEvent.EntryChange(change.kind(), fullPath, fullPrev, stat));
        }
        return prefixed;
    }

    private final class MountTableTransaction extends StagedVfsTransaction {
        @Override
        public VfsChangeEvent commit() throws IOException {
            ensureActive();
            // Validate every target mount before starting any backend write
            for (StagedOp op : ops) {
                VfsPath path = op.path();
                if (op instanceof StagedOp.Delete && isMountOrAncestor(path)) {
                    throw new VfsException("Cannot delete active mount point or its ancestor: " + path);
                }
                if (op instanceof StagedOp.Move move) {
                    if (isMountOrAncestor(path) || isMountOrAncestor(move.to())) {
                        throw new VfsException("Cannot move active mount point or its ancestor: " + path);
                    }
                    requireWritableMount(path);
                    requireWritableMount(move.to());
                } else {
                    requireWritableMount(path);
                }
            }

            boolean crossBackendMove = false;
            for (StagedOp op : ops) {
                if (op instanceof StagedOp.Move mv && requireWritableMount(mv.from()).backend()
                        != requireWritableMount(mv.to()).backend()) crossBackendMove = true;
            }
            Map<VirtualFileSystem, MountGroup> groups = new LinkedHashMap<>();
            List<VfsChangeEvent.EntryChange> previous = transactionChanges.get();
            List<VfsChangeEvent.EntryChange> changes = new ArrayList<>();
            try {
                for (StagedOp op : ops) {
                    MountResolution from = requireWritableMount(op.path());
                    if (op instanceof StagedOp.Move move) {
                        MountResolution to = requireWritableMount(move.to());
                        MountGroup source = group(groups, from, crossBackendMove);
                        MountGroup destination = group(groups, to, crossBackendMove);
                        if (from.backend() == to.backend()) {
                            if (source.tree != null) source.tree.move(from.relativePath(), to.relativePath());
                            source.tx.move(from.relativePath(), to.relativePath());
                        } else {
                            source.tree.copyTo(from.relativePath(), destination.tree, to.relativePath(), destination.tx);
                            source.tree.delete(from.relativePath());
                            source.tx.delete(from.relativePath());
                        }
                        continue;
                    }

                    MountGroup group = group(groups, from, crossBackendMove);
                    VfsPath path = from.relativePath();
                    if (op instanceof StagedOp.PutBytes put) {
                        if (group.tree != null) group.tree.put(path, put.bytes());
                        group.tx.putBytes(path, put.bytes());
                    } else if (op instanceof StagedOp.PutStream put) {
                        if (group.tree != null) group.tree.putStream(path, put.source());
                        group.tx.putStream(path, put.source());
                    } else if (op instanceof StagedOp.Mkdirs) {
                        if (group.tree != null) group.tree.mkdirs(path);
                        group.tx.mkdirs(path);
                    } else if (op instanceof StagedOp.Delete) {
                        if (group.tree != null) group.tree.delete(path);
                        group.tx.delete(path);
                    }
                }
                transactionChanges.set(changes);
                Map<VfsWriteTransaction, Object> reservations = new java.util.IdentityHashMap<>();
                groups.forEach((backend, group) -> reservations.put(group.tx,
                        group.tx.coordinationKey() == group.tx ? backend : group.tx.coordinationKey()));
                TransactionSupport.commit(groups.values().stream().map(MountGroup::tx).toList(), reservations::get);
                committed = true;
            } finally {
                if (previous == null) transactionChanges.remove();
                else transactionChanges.set(previous);
                for (MountGroup group : groups.values()) group.tx.close();
            }
            if (previous != null) {
                previous.addAll(changes);
                return new VfsChangeEvent(sourceId, VfsChangeEvent.ChangeOrigin.INTERNAL_WRITE,
                        0L, System.currentTimeMillis(), changes);
            }
            VfsChangeEvent event = dispatcher.dispatch(sourceId, VfsChangeEvent.ChangeOrigin.INTERNAL_WRITE, changes);
            return event != null ? event : new VfsChangeEvent(sourceId, VfsChangeEvent.ChangeOrigin.INTERNAL_WRITE,
                    0L, System.currentTimeMillis(), List.of());
        }

        private MountGroup group(Map<VirtualFileSystem, MountGroup> groups, MountResolution resolution,
                                 boolean withTree) throws IOException {
            MountGroup group = groups.get(resolution.backend());
            if (group == null) {
                TransactionTree tree = withTree ? new TransactionTree(resolution.backend()) : null;
                group = new MountGroup(resolution.backend().beginTransaction(), tree);
                groups.put(resolution.backend(), group);
            }
            return group;
        }

        @Override
        public void rollback() {
            if (!committed && !rolledBack) {
                rolledBack = true;
                ops.clear();
            }
        }
    }

    private record MountGroup(VfsWriteTransaction tx, TransactionTree tree) {
    }

    private static final class MountEntry {
        final VfsPath mountPoint;
        final VirtualFileSystem backend;
        final boolean closeBackendOnUnmount;
        final VfsSubscription forwardSubscription;

        private MountEntry(
                VfsPath mountPoint,
                VirtualFileSystem backend,
                boolean closeBackendOnUnmount,
                VfsSubscription forwardSubscription
        ) {
            this.mountPoint = mountPoint;
            this.backend = backend;
            this.closeBackendOnUnmount = closeBackendOnUnmount;
            this.forwardSubscription = forwardSubscription;
        }

        VfsPath mountPoint() {
            return mountPoint;
        }

        VirtualFileSystem backend() {
            return backend;
        }

        void closeForwarding() {
            forwardSubscription.close();
        }
    }

    private final class MountHandle implements VfsSubscription {
        private final MountEntry entry;
        private final AtomicBoolean handleClosed = new AtomicBoolean(false);

        private MountHandle(MountEntry entry) {
            this.entry = entry;
        }

        @Override
        public void close() {
            if (handleClosed.compareAndSet(false, true)) {
                unmount(entry);
            }
        }

        @Override
        public boolean isClosed() {
            return handleClosed.get() || mounts.get(entry.mountPoint.asString()) != entry;
        }

        @Override
        public VfsPath watchedPrefix() {
            return entry.mountPoint;
        }
    }
}

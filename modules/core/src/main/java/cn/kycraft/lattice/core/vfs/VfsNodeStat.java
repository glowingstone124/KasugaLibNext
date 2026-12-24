package cn.kycraft.lattice.core.vfs;

import java.util.Optional;

/**
 * Metadata snapshot for one logical path. Query {@link VirtualFileSystem#stat}
 * for the available metadata and {@link VirtualFileSystem#statWithHash} when
 * the file's content fingerprint is required.
 *
 * @param path logical path in the queried filesystem's namespace
 * @param kind whether the node is missing, a file, or a directory
 * @param size file size in bytes; the directory and missing factories use zero
 * @param lastModifiedMillis backend-reported last modification time in milliseconds;
 *         the missing factory uses zero
 * @param sha256 optional SHA-256 content fingerprint, represented as hexadecimal
 *         text by the built-in fingerprinting operations
 */
public record VfsNodeStat(
        VfsPath path,
        VfsNodeKind kind,
        long size,
        long lastModifiedMillis,
        Optional<String> sha256
) {
    /**
     * Describes a logical path that has no node. The size and timestamp are zero
     * and the fingerprint is empty.
     *
     * @param path queried logical path
     * @return missing-node metadata
     */
    public static VfsNodeStat missing(VfsPath path) {
        return new VfsNodeStat(path, VfsNodeKind.MISSING, 0L, 0L, Optional.empty());
    }

    /**
     * Describes a directory using the supplied time, zero file size and an empty
     * content fingerprint.
     *
     * @param path directory path
     * @param lastModifiedMillis backend-reported directory modification time in milliseconds
     * @return directory metadata
     */
    public static VfsNodeStat directory(VfsPath path, long lastModifiedMillis) {
        return new VfsNodeStat(path, VfsNodeKind.DIRECTORY, 0L, lastModifiedMillis, Optional.empty());
    }

    /**
     * Describes a regular file using the supplied metadata and optional fingerprint.
     *
     * @param path file path
     * @param size file size in bytes
     * @param lastModifiedMillis backend-reported file modification time in milliseconds
     * @param sha256 computed fingerprint when available, otherwise {@link Optional#empty()}
     * @return file metadata
     */
    public static VfsNodeStat file(VfsPath path, long size, long lastModifiedMillis, Optional<String> sha256) {
        return new VfsNodeStat(path, VfsNodeKind.FILE, size, lastModifiedMillis, sha256);
    }

    /**
     * Tests whether this snapshot describes a present node.
     *
     * @return true if the kind differs from {@link VfsNodeKind#MISSING}
     */
    public boolean exists() {
        return kind != VfsNodeKind.MISSING;
    }

    /**
     * Tests for the regular-file kind.
     *
     * @return true if the kind is {@link VfsNodeKind#FILE}
     */
    public boolean isFile() {
        return kind == VfsNodeKind.FILE;
    }

    /**
     * Tests for the directory kind.
     *
     * @return true if the kind is {@link VfsNodeKind#DIRECTORY}
     */
    public boolean isDirectory() {
        return kind == VfsNodeKind.DIRECTORY;
    }
}

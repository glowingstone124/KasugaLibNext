package cn.kycraft.lattice.core.resource.pack;

import cn.kycraft.lattice.core.vfs.VfsInvalidPathException;
import cn.kycraft.lattice.core.vfs.VfsPath;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Provides file reads and kind checks within one scoped resource pack. A prefix and a
 * path identify an entry in the pack; the concrete adapter controls storage and naming.
 */
public interface ScopedPackResources {
    /**
     * Normalizes a legacy resource/workspace path into a {@link VfsPath}, stripping only
     * identity {@code .} segments while rejecting traversal ({@code ..}), empty internal
     * segments, backslashes, colons, and control characters.
     * Leading and trailing slashes are removed; an empty result denotes the logical root.
     *
     * @param raw scoped path text
     * @return the pack-relative logical path
     * @throws VfsInvalidPathException if the text is not a valid logical path
     */
    public static VfsPath toLogicalPath(String raw) {
        if (raw == null) {
            throw new VfsInvalidPathException("Path segment must not be null");
        }
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < 0x20 || c == 0x7F || c == '\\' || c == ':') {
                throw new VfsInvalidPathException("Path contains forbidden characters: " + raw);
            }
        }
        int start = 0;
        int end = raw.length();
        while (start < end && raw.charAt(start) == '/') {
            start++;
        }
        while (end > start && raw.charAt(end - 1) == '/') {
            end--;
        }
        if (start >= end) {
            return VfsPath.ROOT;
        }
        String[] parts = raw.substring(start, end).split("/", -1);
        List<String> segments = new ArrayList<>(parts.length);
        for (String part : parts) {
            if (part.isEmpty()) {
                throw new VfsInvalidPathException("VFS path segment must not be empty: " + raw);
            }
            if (".".equals(part)) {
                continue;
            }
            VfsPath.validateSegment(part);
            segments.add(part);
        }
        return VfsPath.ofSegments(segments);
    }

    /**
     * Joins a normalized prefix and subpath. A null or empty part adds no segments; root
     * as the subpath therefore leaves the prefix unchanged.
     *
     * @param prefix pack-relative prefix, or null for root
     * @param path path relative to the prefix, or null for the prefix itself
     * @return the combined logical path
     * @throws VfsInvalidPathException if a nonempty part is not a valid logical path
     */
    public static VfsPath toLogicalPath(String prefix, String path) {
        VfsPath prefixPath = (prefix == null || prefix.isEmpty()) ? VfsPath.ROOT : toLogicalPath(prefix);
        if (path == null || path.isEmpty()) {
            return prefixPath;
        }
        VfsPath subPath = toLogicalPath(path);
        return subPath.isRoot() ? prefixPath : prefixPath.resolve(subPath);
    }

    /**
     * Resolves portable scoped path components against a filesystem base without opening
     * the target or creating directories. The returned path need not exist.
     *
     * @param first filesystem base directory
     * @param paths pack-relative components to append in order
     * @return the normalized absolute path under the base
     * @throws IllegalArgumentException if the base is null or the path is not permitted
     */
    public static Path safeResolve(Path first, String... paths) {
        if (first == null) {
            throw new IllegalArgumentException("Base path must not be null");
        }
        Path normalizedBase = first.toAbsolutePath().normalize();
        Path realBase = Files.exists(normalizedBase) ? resolveRealQuietly(normalizedBase) : null;
        Path iter = normalizedBase;
        for (String raw : paths) {
            VfsPath logical = toLogicalPath(raw).requirePortable();
            for (String seg : logical.segments()) {
                iter = iter.resolve(seg);
                if (realBase != null && Files.exists(iter, LinkOption.NOFOLLOW_LINKS)) {
                    Path realIter = resolveRealQuietly(iter);
                    if (realIter == null || !realIter.startsWith(realBase)) {
                        throw new IllegalArgumentException("Path is not safe (escapes base via symlink): " + raw);
                    }
                }
            }
        }
        Path normalizedResolved = iter.normalize();
        if (!normalizedResolved.startsWith(normalizedBase)) {
            throw new IllegalArgumentException("Path is not safe (relative to the first path)");
        }
        return normalizedResolved;
    }

    private static Path resolveRealQuietly(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return null;
        }
    }
    /**
     * Removes leading forward slashes; it does not otherwise normalize the text.
     *
     * @param path text from which to remove leading slashes
     * @return the suffix after all leading slashes, possibly empty
     */
    public static String firstSplash(String path){
        while(path.startsWith("/"))
            path = path.substring(1);
        return path;
    }
    /**
     * Opens the selected pack entry for reading. The caller owns the returned stream.
     *
     * @param prefix pack-relative prefix
     * @param path entry path relative to the prefix
     * @return an input stream positioned at the beginning of the file
     * @throws IOException if the entry cannot be opened
     */
    public InputStream open(String prefix, String path) throws IOException;
    /**
     * Checks whether the selected entry exists.
     *
     * @param prefix pack-relative prefix
     * @param path entry path relative to the prefix
     * @return whether the selected entry exists
     */
    public boolean exists(String prefix, String path);
    /**
     * Checks whether the selected entry is a regular file.
     *
     * @param prefix pack-relative prefix
     * @param path entry path relative to the prefix
     * @return whether the selected entry is a regular file
     */
    public boolean isRegularFile(String prefix, String path);
    /**
     * Checks whether the selected entry is a directory.
     *
     * @param prefix pack-relative prefix
     * @param path entry path relative to the prefix
     * @return whether the selected entry is a directory
     */
    public boolean isDirectory(String prefix, String path);

    /**
     * Returns the name supplied by this pack adapter.
     *
     * @return the adapter-provided pack name
     */
    String getName();
}

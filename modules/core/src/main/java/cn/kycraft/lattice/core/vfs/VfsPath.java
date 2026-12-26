package cn.kycraft.lattice.core.vfs;

import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Immutable, platform-independent, normalized logical path within a {@link VirtualFileSystem}.
 * Always uses {@code /} as separator, omits leading/trailing slashes, and rejects traversal.
 * Physical backends additionally enforce {@link #requirePortable()} before resolving
 * a logical path on disk; archive names such as {@code con.json} remain addressable.
 */
public final class VfsPath implements Comparable<VfsPath> {
    /**
     * The shared logical root: zero segments and an empty {@link #asString()} value.
     */
    public static final VfsPath ROOT = new VfsPath(List.of(), "");

    private static final Set<String> WINDOWS_RESERVED_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
    );

    private final List<String> segments;
    private final String normalized;

    private VfsPath(List<String> segments, String normalized) {
        this.segments = segments;
        this.normalized = normalized;
    }

    /**
     * Parses a slash-separated logical path. Leading and trailing slashes are
     * trimmed; an empty string or a string of slashes denotes {@link #ROOT}.
     * Every remaining component must be a valid segment. For example,
     * {@code /models/train/} becomes {@code models/train}.
     *
     * @param rawPath path text in VFS syntax
     * @return the immutable logical path
     * @throws VfsInvalidPathException if the text is null or contains invalid path syntax
     */
    public static VfsPath of(String rawPath) {
        if (rawPath == null) {
            throw new VfsInvalidPathException("VFS path must not be null");
        }
        checkGlobalForbiddenChars(rawPath);

        int start = 0;
        int end = rawPath.length();
        while (start < end && rawPath.charAt(start) == '/') {
            start++;
        }
        while (end > start && rawPath.charAt(end - 1) == '/') {
            end--;
        }
        if (start >= end) {
            return ROOT;
        }

        String trimmed = rawPath.substring(start, end);
        String[] parts = trimmed.split("/", -1);
        return buildFromValidatedSegments(parts);
    }

    /**
     * Builds a logical path from individual names in root-to-leaf order.
     * The new path takes an immutable snapshot of the supplied list.
     *
     * @param rawSegments path components; an empty list denotes {@link #ROOT}
     * @return the logical path
     * @throws VfsInvalidPathException if the list is null or any component is invalid
     */
    public static VfsPath ofSegments(List<String> rawSegments) {
        if (rawSegments == null) {
            throw new VfsInvalidPathException("Segments list must not be null");
        }
        if (rawSegments.isEmpty()) {
            return ROOT;
        }
        List<String> validated = new ArrayList<>(rawSegments.size());
        for (String segment : rawSegments) {
            validateSegment(segment);
            validated.add(segment);
        }
        return new VfsPath(List.copyOf(validated), String.join("/", validated));
    }

    /**
     * Converts the names of a relative platform path into VFS segments. No file
     * lookup is performed. The empty relative path maps to {@link #ROOT}.
     *
     * @param relativePath relative path whose names should be interpreted as logical segments
     * @return logical path with the same names and order
     * @throws VfsInvalidPathException if the path is null, absolute, or has an invalid segment
     */
    public static VfsPath fromOsRelativePath(Path relativePath) {
        if (relativePath == null) {
            throw new VfsInvalidPathException("Relative path must not be null");
        }
        if (relativePath.isAbsolute()) {
            throw new VfsInvalidPathException("OS path must be relative: " + relativePath);
        }
        if (relativePath.getNameCount() == 1 && relativePath.getName(0).toString().isEmpty()) {
            return ROOT;
        }
        List<String> segs = new ArrayList<>(relativePath.getNameCount());
        for (int i = 0; i < relativePath.getNameCount(); i++) {
            String seg = relativePath.getName(i).toString();
            validateSegment(seg);
            segs.add(seg);
        }
        return new VfsPath(List.copyOf(segs), String.join("/", segs));
    }

    /**
     * Validates one logical name, rather than parsing a whole path. Use this for a
     * single child supplied by a directory listing. Physical-storage naming rules
     * are checked separately by {@link #requirePortable()}.
     *
     * @param segment a nonempty logical path component
     * @throws VfsInvalidPathException if the value is null or is not a valid logical name
     */
    public static void validateSegment(String segment) {
        if (segment == null || segment.isEmpty()) {
            throw new VfsInvalidPathException("VFS path segment must not be empty");
        }
        checkGlobalForbiddenChars(segment);
        if (segment.indexOf('/') >= 0) {
            throw new VfsInvalidPathException("VFS path segment must not contain '/': " + segment);
        }
        if (".".equals(segment) || "..".equals(segment)) {
            throw new VfsInvalidPathException("Path traversal segment is forbidden: " + segment);
        }
    }

    /**
     * Checks every segment against the additional naming rules used by portable disk
     * backends. Logical paths used only in a virtual namespace can be constructed
     * and queried independently of this disk-name check.
     *
     * @return this same path after successful validation
     * @throws VfsInvalidPathException if any segment is unsuitable as a portable disk name
     */
    public VfsPath requirePortable() {
        for (String segment : segments) {
            validatePortableSegment(segment);
        }
        return this;
    }

    private static void validatePortableSegment(String segment) {
        validateSegment(segment);
        for (char c : new char[]{'<', '>', '"', '|', '?', '*'}) {
            if (segment.indexOf(c) >= 0) {
                throw new VfsInvalidPathException("Character forbidden in portable disk path: " + segment);
            }
        }
        char last = segment.charAt(segment.length() - 1);
        if (last == '.' || last == ' ') {
            throw new VfsInvalidPathException("Segment must not end with '.' or space for Windows compatibility: " + segment);
        }
        int dotIdx = segment.indexOf('.');
        String stem = (dotIdx >= 0 ? segment.substring(0, dotIdx) : segment).toUpperCase(Locale.ROOT);
        if (WINDOWS_RESERVED_NAMES.contains(stem)) {
            throw new VfsInvalidPathException("Windows reserved device name is forbidden in VFS path: " + segment);
        }
    }

    private static void checkGlobalForbiddenChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                throw new VfsInvalidPathException("Control or NUL character forbidden in VFS path");
            }
            if (c == '\\') {
                throw new VfsInvalidPathException("Backslash '\\' is forbidden in VFS path (use '/'): " + value);
            }
            if (c == ':') {
                throw new VfsInvalidPathException("Colon ':' (drive letters or ADS) is forbidden in VFS path: " + value);
            }
        }
    }

    private static VfsPath buildFromValidatedSegments(String[] parts) {
        List<String> validated = new ArrayList<>(parts.length);
        for (String part : parts) {
            validateSegment(part);
            validated.add(part);
        }
        return new VfsPath(List.copyOf(validated), String.join("/", validated));
    }

    /**
     * Tests whether this path names the virtual root.
     *
     * @return true if it contains no segments
     */
    public boolean isRoot() {
        return segments.isEmpty();
    }

    /**
     * Returns the immutable components in root-to-leaf order.
     *
     * @return path segments, or an empty list for the root
     */
    public List<String> segments() {
        return segments;
    }

    /**
     * Reports the number of names between the root and this path.
     *
     * @return number of segments; zero at the root
     */
    public int segmentCount() {
        return segments.size();
    }

    /**
     * Returns the final logical name.
     *
     * @return the last segment, or {@code null} at the root
     */
    public @Nullable String fileName() {
        return segments.isEmpty() ? null : segments.get(segments.size() - 1);
    }

    /**
     * Returns the directory path one segment closer to the root.
     *
     * @return the parent, {@link #ROOT} for a one-component path, or {@code null} at the root
     */
    public @Nullable VfsPath parent() {
        if (segments.isEmpty()) {
            return null;
        }
        if (segments.size() == 1) {
            return ROOT;
        }
        List<String> parentSegs = segments.subList(0, segments.size() - 1);
        return new VfsPath(List.copyOf(parentSegs), String.join("/", parentSegs));
    }

    /**
     * Parses {@code child} with {@link #of(String)} and appends its components to this
     * path. Leading slashes in the text do not replace the receiver: resolving
     * {@code /drivers} under {@code assets} produces {@code assets/drivers}.
     *
     * @param child path text to append
     * @return the joined logical path
     * @throws VfsInvalidPathException if the child text is invalid
     */
    public VfsPath resolve(String child) {
        VfsPath parsedChild = VfsPath.of(child);
        return resolve(parsedChild);
    }

    /**
     * Appends another path's components. The root is the identity in either position.
     *
     * @param other path to append
     * @return the joined path, or the non-root operand if either operand is the root
     * @throws VfsInvalidPathException if the child is null
     */
    public VfsPath resolve(VfsPath other) {
        if (other == null) {
            throw new VfsInvalidPathException("Child path must not be null");
        }
        if (other.isRoot()) {
            return this;
        }
        if (this.isRoot()) {
            return other;
        }
        List<String> combined = new ArrayList<>(this.segments.size() + other.segments.size());
        combined.addAll(this.segments);
        combined.addAll(other.segments);
        return new VfsPath(List.copyOf(combined), this.normalized + "/" + other.normalized);
    }

    /**
     * Removes this path's segment prefix from a descendant path.
     * For example, {@code VfsPath.of("assets").relativize(VfsPath.of("assets/models"))}
     * yields {@code models}.
     *
     * @param other this path or one of its descendants
     * @return the remaining suffix; {@link #ROOT} for equal paths
     * @throws VfsInvalidPathException if the argument is null or has a different prefix
     */
    public VfsPath relativize(VfsPath other) {
        if (other == null || !other.startsWith(this)) {
            throw new VfsInvalidPathException("Cannot relativize '" + other + "' against '" + this + "'");
        }
        if (other.segments.size() == this.segments.size()) {
            return ROOT;
        }
        List<String> sub = other.segments.subList(this.segments.size(), other.segments.size());
        return new VfsPath(List.copyOf(sub), String.join("/", sub));
    }

    /**
     * Tests a complete, case-sensitive segment prefix. Thus {@code art} matches
     * {@code art/train}, while {@code artist} is a different first segment.
     *
     * @param prefix candidate prefix
     * @return true for the root, an equal path, or an ancestor; false for {@code null}
     */
    public boolean startsWith(VfsPath prefix) {
        if (prefix == null) {
            return false;
        }
        if (prefix.isRoot()) {
            return true;
        }
        if (this.segments.size() < prefix.segments.size()) {
            return false;
        }
        return this.segments.subList(0, prefix.segments.size()).equals(prefix.segments);
    }

    /**
     * Returns the normalized text used as the logical path key.
     *
     * @return slash-joined segments without outer slashes; an empty string at the root
     */
    public String asString() {
        return normalized;
    }

    /**
     * Orders paths lexicographically by their normalized, case-sensitive string
     * representations, independently of the host filesystem.
     *
     * @param other path to compare
     * @return a negative number, zero, or a positive number as this path sorts
     *         before, equal to, or after the other path
     */
    @Override
    public int compareTo(VfsPath other) {
        return this.normalized.compareTo(other.normalized);
    }

    /**
     * Compares paths by their normalized string contents.
     *
     * @param obj object to compare
     * @return true for another VFS path with the same normalized spelling
     */
    @Override
    public boolean equals(Object obj) {
        return this == obj || (obj instanceof VfsPath other && Objects.equals(normalized, other.normalized));
    }

    /**
     * Returns the hash of the normalized path string.
     *
     * @return hash code consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        return normalized.hashCode();
    }

    /**
     * Formats a path for display, using {@code /} for the root.
     *
     * @return the normalized text for a non-root path or a single slash for the root
     */
    @Override
    public String toString() {
        return normalized.isEmpty() ? "/" : normalized;
    }
}

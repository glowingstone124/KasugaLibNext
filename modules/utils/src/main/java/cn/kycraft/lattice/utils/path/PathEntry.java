package cn.kycraft.lattice.utils.path;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** Mutable path represented as a list of path segments. */
public class PathEntry extends ArrayList<String> {

    /** Pattern accepting both slash styles when extending an entry. */
    protected static Pattern p = Pattern.compile("[\\\\/]");
    /**
     * Copies the segments from a parent entry.
     *
     * @param parent source path segments
     */
    public PathEntry(PathEntry parent) {
        super(parent);
    }
    /**
     * Copies the segments from a list.
     *
     * @param parent source path segments
     */
    public PathEntry(List<String> parent) {
        super(parent);
    }
    /** Creates an empty path entry. */
    public PathEntry() {
        super();
    }

    /**
     * Parses a path using the supplied segment separator expression.
     *
     * @param path path text to parse
     * @param separator regular expression separating path segments
     * @return parsed path entry
     */
    public static PathEntry parse(String path, String separator) {
        PathEntry entry = new PathEntry();
        entry.addAll(Arrays.asList(path.split(separator)));
        return entry;
    }

    /**
     * Parses a path using the current operating system's separator.
     *
     * @param path path text to parse
     * @return parsed path entry
     */
    public static PathEntry parse(String path) {
        // Use operating system file separator as default (File.separator)
        return parse(path, File.separator);
    }

    /**
     * Parses a path containing either slash style.
     *
     * @param path path text to parse
     * @return parsed path entry
     */
    public static PathEntry parseAny(String path) {
        return parse(path, "[\\\\/]");
    }

    @Override
    public boolean equals(Object o) {
        return super.equals(o);
    }

    /**
     * Appends the segments in {@code subPath} to this entry.
     *
     * @param subPath path text whose segments are appended
     * @return a new extended entry
     */
    public PathEntry extend(String subPath) {
        PathEntry extended = new PathEntry();
        extended.addAll(this);
        extended.addAll(Arrays.asList(p.split(subPath)));
        return extended;
    }

    @Override
    public String toString() {
        return String.join(File.separator, this);
    }

    /**
     * Returns the parent path formed by removing the final segment.
     *
     * @return the parent entry
     * @throws IndexOutOfBoundsException if this entry is empty
     */
    public PathEntry getParent() {
        return new PathEntry(subList(0, size() - 1));
    }
}

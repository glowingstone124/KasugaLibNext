package cn.kycraft.lattice.utils.path;

import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.stream.Collectors;

/** Ordered collection of segment filters used to build a path-filter tree. */
public class PathEntryFilter extends ArrayList<PathFilter> {

    /** Creates an empty filter sequence. */
    public PathEntryFilter() {}

    /**
     * Creates a filter sequence containing the supplied filters.
     *
     * @param filters initial filters
     */
    public PathEntryFilter(Collection<PathFilter> filters) {
        super(filters);
    }
    @Override
    public String toString() {
        return this.stream().map(Object::toString).collect(Collectors.joining(File.pathSeparator));
    }
}

package cn.kycraft.lattice.utils.path;

import java.util.Objects;
import java.util.regex.Pattern;

/** Tests one path segment during path-tree matching. */
public interface PathFilter {

    /**
     * Tests one path segment.
     *
     * @param pathPart one path segment
     * @return the matching state for the segment
     */
    public Result test(String pathPart);

    /** Returns a stable description of this filter. */
    public String toString();

    /**
     * Reports whether a recursive filter also matches the directory containing its descendants.
     *
     * @return {@code true} when the current path can match itself
     */
    public default boolean willMatchSelf() {
        return false;
    }

    /** Result states used by path-tree traversal. */
    public static enum Result {
        /** Initial state before the first segment is tested. */
        INITIAL,
        /** The current segment does not match. */
        REJECT,
        /** The recursive wildcard accepts another segment. */
        RECURSIVE_ACCEPT,
        /** The current segment matches. */
        ACCEPT,
        /** The current branch returns a match to its caller. */
        RETURN
    }


    /** Filter backed by a glob expression over one path segment. */
    public class GlobPathFilter implements PathFilter {

        private final boolean wildcardRecursive;
        private final Pattern pattern;
        private final String globString;

        /**
         * Creates a filter from a glob expression.
         *
         * @param glob glob expression for one path segment
         */
        public GlobPathFilter(String glob) {
            if (glob == null) {
                throw new IllegalArgumentException("Glob pattern cannot be null");
            }

            this.globString = glob;

            if ("**".equals(glob)) {
                this.wildcardRecursive = true;
                this.pattern = null;
            } else {
                this.wildcardRecursive = false;
                this.pattern = Pattern.compile(globToRegex(glob));
            }
        }

        /**
         * Tests one path segment against this glob.
         *
         * @param pathPart one path segment
         * @return the matching state for the segment
         */
        @Override
        public Result test(String pathPart) {
            if (wildcardRecursive) {
                return Result.RECURSIVE_ACCEPT;
            }

            if (pattern != null && pattern.matcher(pathPart).matches()) {
                return Result.ACCEPT;
            }

            return Result.REJECT;
        }

        private static String globToRegex(String glob) {
            StringBuilder sb = new StringBuilder("^");
            for (char c : glob.toCharArray()) {
                switch (c) {
                    case '*':
                        sb.append(".*");
                        break;
                    case '?':
                        sb.append(".");
                        break;
                    // 转义正则中的特殊字符
                    case '.':
                    case '(':
                    case ')':
                    case '+':
                    case '|':
                    case '^':
                    case '$':
                    case '@':
                    case '%':
                    case '{':
                    case '}':
                    case '[':
                    case ']':
                    case '\\':
                        sb.append('\\').append(c);
                        break;
                    default:
                        sb.append(c);
                        break;
                }
            }
            sb.append('$');
            return sb.toString();
        }

        /** Returns the source glob expression. */
        @Override
        public String toString() {
            return "GlobPathFilter{"+ globString + '}';
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) return true;
            if (!(object instanceof GlobPathFilter that)) return false;
            return wildcardRecursive == that.wildcardRecursive && Objects.equals(pattern, that.pattern);
        }

        @Override
        public int hashCode() {
            return Objects.hash(wildcardRecursive, pattern);
        }

        /** Reports whether this filter is recursive. */
        @Override
        public boolean willMatchSelf() {
            return wildcardRecursive;
        }
    }

    /** Filter used as the root marker before the first path segment. */
    public static class InitPathFilter implements PathFilter {

        /** Creates the root marker filter. */
        public InitPathFilter() {}

        /**
         * Accepts the initial traversal state.
         *
         * @param pathPart ignored initial segment
         * @return {@link Result#INITIAL}
         */
        @Override
        public Result test(String pathPart) {
            return Result.INITIAL;
        }

        /** Returns the filter description. */
        @Override
        public String toString() {
            return "InitPathFilter{}";
        }

        @Override
        public boolean equals(Object object) {
            if (this == object) return true;
            if (!(object instanceof InitPathFilter)) return false;
            return true;
        }

        @Override
        public int hashCode() {
            return Objects.hash(InitPathFilter.class);
        }
    }

    /** Shared root filter for path-tree construction. */
    public static InitPathFilter INIT = new InitPathFilter();
}

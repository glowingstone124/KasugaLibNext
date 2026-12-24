package cn.kycraft.lattice.rendering.models.uml.dynamic.fsm;

import com.mojang.serialization.Codec;

/**
 * A namespace-qualified identifier used by the animation state machine.
 * A namespace contains one or more characters from {@code [a-z0-9_.-]}, and path characters
 * come from {@code [a-z0-9_./-]}. A bare path is parsed in the {@code minecraft} namespace.
 *
 * <p>{@link #fromNamespaceAndPath(String, String)} requires both components to be nonempty.
 * The string parsers also accept a qualified identifier with an empty path, such as {@code demo:}.
 * {@link #toString()} and {@link #CODEC} write the qualified spelling.</p>
 */
public final class Id implements Comparable<Id> {

    private static final String DEFAULT_NAMESPACE = "minecraft";

    private final String namespace;
    private final String path;

    private Id(String namespace, String path) {
        this.namespace = namespace;
        this.path = path;
    }

    /**
     * Creates an identifier from two validated, nonempty components.
     *
     * @param namespace the namespace to store
     * @param path the path to store
     * @return an identifier with the supplied components
     * @throws IllegalArgumentException if either component is null, empty or contains an invalid character
     */
    public static Id fromNamespaceAndPath(String namespace, String path) {
        if (namespace == null || namespace.isEmpty() || !isValidNamespace(namespace)) {
            throw new IllegalArgumentException("Invalid id namespace: " + namespace);
        }
        if (path == null || path.isEmpty() || !isValidPath(path)) {
            throw new IllegalArgumentException("Invalid id path: " + path);
        }
        return new Id(namespace, path);
    }

    /**
     * Parses a qualified identifier or a bare path.
     * A bare path uses the {@code minecraft} namespace.
     *
     * @param input the identifier text
     * @return the parsed identifier
     * @throws IllegalArgumentException if the text is null, empty or has invalid components
     */
    public static Id parse(String input) {
        Id id = tryParse(input);
        if (id == null) {
            throw new IllegalArgumentException("Invalid id (expected namespace:path): " + input);
        }
        return id;
    }

    /**
     * Tries to parse an identifier as written.
     * A bare path uses the {@code minecraft} namespace; a qualified spelling supplies its own namespace
     * and can include an empty path.
     *
     * @param input the identifier text
     * @return the parsed identifier, or {@code null} if the text is null, empty or has invalid components
     */
    public static Id tryParse(String input) {
        if (input == null || input.isEmpty()) {
            return null;
        }
        int colon = input.indexOf(':');
        String namespace;
        String path;
        if (colon >= 0) {
            namespace = input.substring(0, colon);
            path = input.substring(colon + 1);
            if (namespace.isEmpty()) {
                // ":path" — empty namespace is not valid (the default-namespace rule only applies to bare paths)
                return null;
            }
        } else {
            namespace = DEFAULT_NAMESPACE;
            path = input;
        }
        if (!isValidNamespace(namespace) || !isValidPath(path)) {
            return null;
        }
        return new Id(namespace, path);
    }

    /**
     * Reads the namespace of this identifier.
     *
     * @return the explicit namespace, or {@code minecraft} for a parsed bare path
     */
    public String getNamespace() {
        return namespace;
    }

    /**
     * Reads the path of this identifier.
     *
     * @return the stored path, which may be empty for an explicitly qualified input
     */
    public String getPath() {
        return path;
    }

    /**
     * Formats the identifier with its namespace and path separated by a colon.
     *
     * @return the qualified spelling, including the trailing colon when the path is empty
     */
    @Override
    public String toString() {
        return namespace + ":" + path;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Id other)) {
            return false;
        }
        return namespace.equals(other.namespace) && path.equals(other.path);
    }

    @Override
    public int hashCode() {
        // Match Objects.hash(namespace, path) without a varargs array or a serialized cache.
        return 31 * (31 + namespace.hashCode()) + path.hashCode();
    }

    /**
     * Orders identifiers lexicographically by namespace, then by path.
     *
     * @param other the identifier to compare with
     * @return a negative value, zero or a positive value when this identifier sorts before,
     * equals or sorts after {@code other}, respectively
     */
    @Override
    public int compareTo(Id other) {
        int c = namespace.compareTo(other.namespace);
        return c != 0 ? c : path.compareTo(other.path);
    }

    /**
     * String codec that decodes with {@link #parse(String)} and encodes with {@link #toString()}.
     * This writes the namespace explicitly, including when the source text was a bare path.
     * Decoding an invalid identifier string raises {@link IllegalArgumentException}.
     */
    public static final Codec<Id> CODEC = Codec.STRING.xmap(Id::parse, Id::toString);

    private static boolean isValidNamespace(String namespace) {
        for (int i = 0; i < namespace.length(); i++) {
            if (!isNamespaceChar(namespace.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isValidPath(String path) {
        for (int i = 0; i < path.length(); i++) {
            if (!isPathChar(path.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNamespaceChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == '-';
    }

    private static boolean isPathChar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == '-' || c == '/';
    }
}

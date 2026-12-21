package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Namespaced identity of one target output contract.
 *
 * <p>The non-empty namespace and path are separated by a colon. Each part accepts ASCII letters,
 * digits, underscores, dots and hyphens; the path also accepts slashes. The identifier preserves case.
 *
 * @param id namespaced channel identifier in {@code namespace:path} form
 */
public record TargetChannel(String id) {

    private static final Pattern NAMESPACED_ID =
            Pattern.compile("[A-Za-z0-9_.-]+:[A-Za-z0-9_./-]+");

    /**
     * Creates a channel from the supplied namespace and path identifier.
     *
     * @param id non-null identifier, stored verbatim
     * @throws IllegalArgumentException if the identifier is outside the namespace and path format
     */
    public TargetChannel {
        Objects.requireNonNull(id, "id");
        if (!NAMESPACED_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("target channel must be a namespaced id: " + id);
        }
    }
}

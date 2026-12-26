package cn.kycraft.lattice.rendering.models.uml.dynamic.multiplexer;

/**
 * A named node in a {@link Multiplexer} graph. Subclasses can carry a model reference, material choice or other selection payload. Keep the returned handle when defining transitions: the graph matches their source nodes by object identity.
 *
 * @param <V> concrete type returned by {@link #self()}
 */
public class Variant<V extends Variant<V>> {

    private final String id;

    /**
     * Creates a node with a stable identifier.
     *
     * @param id non-empty identifier, preserved as supplied
     * @throws IllegalArgumentException if the identifier is null or empty
     */
    public Variant(String id) {
        if (id == null || id.isEmpty()) {
            throw new IllegalArgumentException("variant id required");
        }
        this.id = id;
    }

    /**
     * Returns the identifier used by the graph’s name lookup.
     *
     * @return identifier specified at construction
     */
    public String id() {
        return id;
    }

    /**
     * Returns this node as its declared concrete variant type.
     *
     * @return this same node
     */
    @SuppressWarnings("unchecked")
    public V self() {
        return (V) this;
    }
}

package cn.kycraft.lattice.rendering.models.uml.dynamic.multiplexer;

/**
 * Creates the typed node handles used to build a {@link Multiplexer} graph.
 *
 * @param <V> concrete variant handle type
 */
@FunctionalInterface
public interface VariantFactory<V extends Variant<V>> {

    /**
     * Supplies the node for a builder's variant declaration. The builder configures and retains the returned object; outgoing transitions match it by identity.
     *
     * @param id identifier supplied to the builder
     * @return node to configure and use as a transition endpoint
     */
    V create(String id);
}

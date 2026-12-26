package cn.kycraft.lattice.rendering.models.uml.dynamic.multiplexer;

import cn.kycraft.lattice.rendering.models.uml.dynamic.multiplexer.Blackboard;

/**
 * Provides the inputs a {@link Multiplexer} passes to its guards: named string properties plus a {@link Blackboard} for extension values. The host chooses how values are captured for each evaluation.
 */
public interface Context {

    /**
     * Reads a named property, such as a block-state value.
     *
     * @param name property name
     * @return string value or {@code null} when absent
     */
    String property(String name);

    /**
     * Provides the extension values for typed and raw guard predicates.
     *
     * @return the context’s blackboard
     */
    Blackboard data();
}

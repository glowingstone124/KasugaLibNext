package cn.kycraft.lattice.rendering.models.uml.loaders.sources;

import java.util.Optional;

/**
 * Reads one kind of model resource from identifiers it supports. The acceptance check concerns the identifier; a successful check may still yield an empty read.
 *
 * @param <T> accepted identifier type
 * @param <R> resource value type
 */
public interface Source<T, R> {

    /**
     * Reads the resource addressed by an identifier accepted by this source.
     *
     * @param input resource identifier
     * @return the resource value when available
     */
    Optional<R> getInput(T input);

    /**
     * Provides the name used as the registration key within a source manager.
     *
     * @return source name
     */
    String name();

    /**
     * Describes the Java type accepted as a typed identifier.
     *
     * @return identifier class
     */
    Class<T> getInputType();
    /**
     * Describes the Java type carried by a present result.
     *
     * @return resource value class
     */
    Class<R> getOutputType();

    /**
     * Tests whether this source can attempt a read using the supplied identifier.
     *
     * @param input prospective resource identifier
     * @return whether the identifier is accepted
     */
    boolean isValidInput(Object input);
}

package cn.kycraft.lattice.registration.data_driven.pipeline;

import cn.kycraft.lattice.registration.data_driven.validation.ValidationContext;

/**
 * Read-only preparation environment for handlers that build domain artifacts.
 */
@FunctionalInterface
public interface ArtifactPreparationContext {
    /**
     * Returns a validation context whose current definition is {@code definition}.
     *
     * @param definition definition being prepared
     * @return validation context scoped to the definition
     */
    ValidationContext validationFor(LocatedDefinition<?> definition);
}

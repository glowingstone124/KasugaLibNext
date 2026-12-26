package cn.kycraft.lattice.rendering.models.uml.loaders.assembly;

/** Extension point for a host-specific assembler; the cache remains format-neutral. */
@FunctionalInterface
public interface ModelAssembler {
    /**
     * Combines the ordered parts according to this assembler’s implementation.
     *
     * @param request body, components, source revisions and bind policy
     * @return an assembled model with mappings whose request matches the supplied request
     */
    ModelAssembly assemble(ModelAssembly.Request request);
    /**
     * Selects the default CPU assembler and built-in morph remapping rules.
     *
     * @return the shared standard assembler
     */
    static ModelAssembler standard() { return DefaultModelAssembler.INSTANCE; }
    /**
     * Creates a standard assembler using the supplied rule for remapping morph definitions.
     *
     * @param morphs remapper applied when projecting source morphs onto assembled geometry
     * @return a standard assembler configured with this remapper
     * @throws NullPointerException if the remapper is null
     */
    static ModelAssembler standard(MorphRemapper morphs) { return new DefaultModelAssembler(morphs); }
}

package cn.kycraft.lattice.shader;

import java.util.List;

/**
 * Immutable declarations and executable statements for one shader stage.
 * The GLSL backend preserves the order within each list.
 *
 * @param structs named struct types emitted before the stage globals
 * @param globals uniforms, samplers, stage inputs, and stage outputs
 * @param rawPreamble trusted GLSL fragments emitted after the version directive and before the structs
 * @param rawDeclarations trusted GLSL fragments emitted after the globals and before {@code main}
 * @param entryPoint statement block emitted as the body of {@code main}
 */
public record ShaderModule(
        List<ShaderStructType> structs,
        List<ShaderGlobal> globals,
        List<String> rawPreamble,
        List<String> rawDeclarations,
        ShaderIr.Block entryPoint
) {
    /**
     * Creates a module containing stage declarations and an entry-point block.
     * All collections are defensively copied. The copies retain their elements
     * in order; the entry-point block is stored as supplied.
     *
     * @param structs nominal structs declared in this stage
     * @param globals uniforms, samplers, inputs, and outputs
     * @param rawPreamble trusted source lines emitted before declarations
     * @param rawDeclarations trusted declarations emitted before the entry point
     * @param entryPoint executable stage statements
     * @throws NullPointerException if a list or any element of a list is null
     */
    public ShaderModule {
        structs = List.copyOf(structs);
        globals = List.copyOf(globals);
        rawPreamble = List.copyOf(rawPreamble);
        rawDeclarations = List.copyOf(rawDeclarations);
    }

    /**
     * Creates a module without structs or raw source fragments.
     *
     * @param globals stage globals, copied in declaration order
     * @param entryPoint statement block emitted as the body of {@code main}
     * @throws NullPointerException if the globals list or one of its elements is null
     */
    public ShaderModule(List<ShaderGlobal> globals, ShaderIr.Block entryPoint) {
        this(List.of(), globals, List.of(), List.of(), entryPoint);
    }
}

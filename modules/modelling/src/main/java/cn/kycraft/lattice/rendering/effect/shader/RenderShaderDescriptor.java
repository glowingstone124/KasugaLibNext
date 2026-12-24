package cn.kycraft.lattice.rendering.effect.shader;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import cn.kycraft.lattice.shader.ShaderProgram;
import cn.kycraft.lattice.shader.ShaderParameter;
import cn.kycraft.lattice.shader.ShaderParameterSchema;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceProvider;

import java.io.IOException;
import java.util.Objects;

/** Immutable shader source and preload declaration. Runtime metrics live on its registration. */
public final class RenderShaderDescriptor {
    private final ResourceLocation id;
    private final VertexFormat vertexFormat;
    private final RenderShaderFactory factory;
    private final ShaderProgram generatedProgram;
    private final SourceKind sourceKind;
    private final ShaderPreloadPolicy preloadPolicy;
    private final int preloadPriority;
    private final ShaderFailurePolicy failurePolicy;
    private final ShaderParameterSchema parameterSchema;

    private RenderShaderDescriptor(Builder builder) {
        id = Objects.requireNonNull(builder.id, "id");
        vertexFormat = Objects.requireNonNull(builder.vertexFormat, "vertexFormat");
        factory = builder.factory;
        generatedProgram = builder.generatedProgram;
        sourceKind = Objects.requireNonNull(builder.sourceKind, "sourceKind");
        preloadPolicy = Objects.requireNonNull(builder.preloadPolicy, "preloadPolicy");
        preloadPriority = builder.preloadPriority;
        failurePolicy = Objects.requireNonNull(builder.failurePolicy, "failurePolicy");
        parameterSchema = ShaderParameterSchema.of(builder.exposedParameters);
        if (sourceKind == SourceKind.GENERATED && generatedProgram == null) {
            throw new IllegalStateException("Generated shader requires a ShaderProgram");
        }
        if (sourceKind != SourceKind.GENERATED && factory == null) {
            throw new IllegalStateException("Resource shader requires a factory");
        }
    }

    /**
     * Describes a resource-pack shader using Minecraft’s standard shader factory. This creates a
     * descriptor, not a loaded shader.
     *
     * @param id resource ID of the shader
     * @param vertexFormat Minecraft vertex layout supplied to the factory
     * @return a descriptor with source kind {@link SourceKind#RESOURCE}
     */
    public static RenderShaderDescriptor standard(ResourceLocation id, VertexFormat vertexFormat) {
        return builder(id, vertexFormat).resource().build();
    }

    /**
     * Describes a generated program with the supplied vertex layout. The program supplies the
     * resource ID and exposed parameter schema.
     *
     * @param program graphics or fullscreen program to translate when prepared
     * @param vertexFormat Minecraft vertex layout for the generated shader
     * @return a generated-source descriptor
     */
    public static RenderShaderDescriptor generated(ShaderProgram program, VertexFormat vertexFormat) {
        Objects.requireNonNull(program, "program");
        return new Builder(ResourceLocation.parse(program.id()), vertexFormat)
                .generatedProgram(program)
                .build();
    }

    /**
     * Describes a fullscreen program using Minecraft’s blit-screen vertex format. For a graphics
     * program, use the overload that accepts a vertex format.
     *
     * @param program fullscreen program to translate when prepared
     * @return a generated fullscreen descriptor
     * @throws IllegalArgumentException if the program is not fullscreen
     */
    public static RenderShaderDescriptor generated(ShaderProgram program) {
        Objects.requireNonNull(program, "program");
        if (program.kind() != ShaderProgram.Kind.FULLSCREEN) {
            throw new IllegalArgumentException(
                    "Graphics generated programs require an explicit Minecraft vertex format"
            );
        }
        return generated(program, DefaultVertexFormat.BLIT_SCREEN);
    }

    /**
     * Starts a descriptor builder with the standard Minecraft factory, eager preload, priority
     * zero and failure policy {@link ShaderFailurePolicy#DISABLE_PIPELINE}. The initial source
     * kind is {@link SourceKind#CUSTOM_FACTORY}; {@link Builder#resource()} explicitly selects
     * resource-pack mode.
     *
     * @param id shader resource ID
     * @param vertexFormat Minecraft vertex layout
     * @return a new builder
     */
    public static Builder builder(ResourceLocation id, VertexFormat vertexFormat) {
        return new Builder(id, vertexFormat);
    }

    /**
     * Identifies this shader in the registry and source resources.
     *
     * @return the shader resource ID
     */
    public ResourceLocation id() { return id; }
    /**
     * Returns the vertex layout supplied when the shader instance is created.
     *
     * @return the configured Minecraft vertex format
     */
    public VertexFormat vertexFormat() { return vertexFormat; }
    /**
     * Reports which source path the descriptor uses.
     *
     * @return the resource, generated or custom-factory kind
     */
    public SourceKind sourceKind() { return sourceKind; }
    /**
     * Returns the declared scheduling policy.
     *
     * @return the shader preload policy
     */
    public ShaderPreloadPolicy preloadPolicy() { return preloadPolicy; }
    /**
     * Returns the priority used by the late-preload queue. Smaller numeric priorities are selected
     * before larger ones among waiting jobs.
     *
     * @return the configured integer priority
     */
    public int preloadPriority() { return preloadPriority; }
    /**
     * Returns the policy governing failure during shader reload.
     *
     * @return the configured failure policy
     */
    public ShaderFailurePolicy failurePolicy() { return failurePolicy; }
    /**
     * Returns the ordered declarations of exposed shader parameters, not a block of current
     * uniform values.
     *
     * @return the immutable parameter schema
     */
    public ShaderParameterSchema parameterSchema() { return parameterSchema; }

    /**
     * Copies the source, vertex format, policies and exposed parameters into an independently
     * configurable builder.
     *
     * @return a builder initialized from this descriptor
     */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * Returns a descriptor with replacement preload settings. It does not queue work or mutate
     * this descriptor.
     *
     * @param policy new preload policy
     * @param priority new queue priority
     * @return the descriptor with the requested settings
     */
    public RenderShaderDescriptor withPreload(ShaderPreloadPolicy policy, int priority) {
        return toBuilder().preloadPolicy(policy).preloadPriority(priority).build();
    }

    PreparedSource prepareSource() {
        if (sourceKind == SourceKind.GENERATED) {
            GeneratedShaderPreloader.Prepared prepared = GeneratedShaderPreloader.prepare(generatedProgram);
            return new PreparedSource(
                    prepared.resources(), prepared.translationNanos(), prepared.cacheHit()
            );
        }
        return PreparedSource.NONE;
    }

    ShaderInstance create(ResourceProvider resources, PreparedSource prepared) throws IOException {
        Objects.requireNonNull(prepared, "prepared");
        if (sourceKind == SourceKind.GENERATED) {
            if (prepared.generatedResources() == null) {
                throw new IllegalStateException("Generated shader source has not been prepared: " + id);
            }
            return new ShaderInstance(prepared.generatedResources().overlay(resources), id, vertexFormat);
        }
        return factory.create(resources, id, vertexFormat);
    }

    /**
     * Builds an immutable source declaration. It records configuration and exposed parameters;
     * building does not compile, link or register a shader.
     */
    public static final class Builder {
        private final ResourceLocation id;
        private final VertexFormat vertexFormat;
        private RenderShaderFactory factory = ShaderInstance::new;
        private ShaderProgram generatedProgram;
        private SourceKind sourceKind = SourceKind.CUSTOM_FACTORY;
        private ShaderPreloadPolicy preloadPolicy = ShaderPreloadPolicy.EAGER;
        private int preloadPriority;
        private ShaderFailurePolicy failurePolicy = ShaderFailurePolicy.DISABLE_PIPELINE;
        private final java.util.List<ShaderParameter> exposedParameters = new java.util.ArrayList<>();

        private Builder(ResourceLocation id, VertexFormat vertexFormat) {
            this.id = Objects.requireNonNull(id, "id");
            this.vertexFormat = Objects.requireNonNull(vertexFormat, "vertexFormat");
        }

        private Builder(RenderShaderDescriptor descriptor) {
            id = descriptor.id;
            vertexFormat = descriptor.vertexFormat;
            factory = descriptor.factory;
            generatedProgram = descriptor.generatedProgram;
            sourceKind = descriptor.sourceKind;
            preloadPolicy = descriptor.preloadPolicy;
            preloadPriority = descriptor.preloadPriority;
            failurePolicy = descriptor.failurePolicy;
            exposedParameters.addAll(descriptor.parameterSchema.parameters());
        }

        /**
         * Selects the supplied factory in place of any generated program.
         *
         * @param value non-null shader factory
         * @return this builder
         */
        public Builder factory(RenderShaderFactory value) {
            factory = Objects.requireNonNull(value, "factory");
            generatedProgram = null;
            sourceKind = SourceKind.CUSTOM_FACTORY;
            return this;
        }

        private Builder generatedProgram(ShaderProgram value) {
            generatedProgram = Objects.requireNonNull(value, "generatedProgram");
            factory = null;
            sourceKind = SourceKind.GENERATED;
            exposedParameters.clear();
            exposedParameters.addAll(value.parameterSchema().parameters());
            return this;
        }

        /**
         * Selects Minecraft resource-pack shader loading with the standard ShaderInstance factory.
         *
         * <p>The other configured policies and exposed declarations are retained.
         *
         * @return this builder
         */
        public Builder resource() {
            generatedProgram = null;
            factory = ShaderInstance::new;
            sourceKind = SourceKind.RESOURCE;
            return this;
        }

        /**
         * Sets when a registered shader is preloaded.
         *
         * @param value preload policy
         * @return this builder
         */
        public Builder preloadPolicy(ShaderPreloadPolicy value) {
            preloadPolicy = Objects.requireNonNull(value, "preloadPolicy");
            return this;
        }

        /**
         * Sets the integer priority for late-preload scheduling.
         *
         * @param value priority; smaller numbers precede larger ones
         * @return this builder
         */
        public Builder preloadPriority(int value) {
            preloadPriority = value;
            return this;
        }

        /**
         * Sets the policy for a shader failure during resource reload.
         *
         * @param value shader failure policy
         * @return this builder
         */
        public Builder failurePolicy(ShaderFailurePolicy value) {
            failurePolicy = Objects.requireNonNull(value, "failurePolicy");
            return this;
        }

        /**
         * Declares a user-adjustable uniform for a resource or custom-factory shader.
         *
         * <p>Generated shaders obtain their exposed parameters from their own program
         * declarations.
         *
         * @param parameter uniform declaration to add
         * @return this builder
         * @throws IllegalStateException if the current source is a generated program
         */
        public Builder expose(ShaderParameter parameter) {
            Objects.requireNonNull(parameter, "parameter");
            if (sourceKind == SourceKind.GENERATED) {
                throw new IllegalStateException("Generated shaders expose parameters through the Java DSL");
            }
            exposedParameters.add(parameter);
            return this;
        }

        /**
         * Builds a descriptor from the current configuration. Identical parameter declarations
         * collapse to their first occurrence.
         *
         * @return a new descriptor
         * @throws IllegalArgumentException if the same parameter name has conflicting declarations
         */
        public RenderShaderDescriptor build() {
            return new RenderShaderDescriptor(this);
        }
    }

    record PreparedSource(
            GeneratedShaderResourceProvider generatedResources,
            long preparationNanos,
            boolean translationCacheHit
    ) {
        private static final PreparedSource NONE = new PreparedSource(null, 0L, false);
    }

    /** Distinguishes the source and construction path of a shader descriptor. */
    public enum SourceKind {
        /** Loads shader resources through Minecraft’s standard shader factory. */
        RESOURCE,
        /**
         * Prepares resources from a Lattice shader program and overlays them on the supplied
         * resources.
         */
        GENERATED,
        /** Creates the shader with the descriptor’s configured factory. */
        CUSTOM_FACTORY
    }
}

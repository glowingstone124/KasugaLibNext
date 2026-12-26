package cn.kycraft.lattice.rendering.models.uml.loaders.assembly;

import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Describes an assembly using resource keys before its models have been published.
 *
 * @param <K> host resource key type
 * @param parts ordered recipe parts, with the body first
 * @param bindTolerance finite positive tolerance for comparing bind matrices of shared bones
 */
public record ModelAssemblyDefinition<K>(List<Part<K>> parts, float bindTolerance) {
    /**
     * Copies the part list and validates recipe-wide IDs, body mappings and tolerance.
     *
     * @param parts ordered recipe parts, with the body first
     * @param bindTolerance finite positive tolerance for comparing bind matrices of shared bones
     * @throws NullPointerException if the part list or an entry is null
     * @throws IllegalArgumentException if the body is missing, IDs repeat, the body aliases bones, or the tolerance is invalid
     */
    public ModelAssemblyDefinition {
        parts = List.copyOf(parts);
        if (parts.isEmpty() || !Float.isFinite(bindTolerance) || bindTolerance <= 0) {
            throw new IllegalArgumentException("body and positive bind tolerance required");
        }
        Set<String> names = new HashSet<>();
        for (Part<K> part : parts) if (!names.add(part.id())) throw new IllegalArgumentException("duplicate part: " + part.id());
        if (!parts.getFirst().boneMappings().isEmpty()) throw new IllegalArgumentException("body bones cannot be aliased");
    }

    /**
     * Describes one source reference and its settings before the model is available.
     *
     * @param <K> host resource key type
     * @param id nonblank part identifier
     * @param source resource key resolved by the host
     * @param boneMappings source-local bone names mapped to target output names
     * @param hiddenMeshes non-negative indices excluded from the source geometry
     * @param matchBodyBones whether component bones may share same-named body bones
     * @param includeDynamics whether to include this component’s dynamics and IK definitions
     */
    public record Part<K>(String id, K source, Map<String, String> boneMappings, Set<Integer> hiddenMeshes,
                          boolean matchBodyBones, boolean includeDynamics) {
        /**
         * Copies named mappings and excluded indices. The resolved source later supplies the skeleton and actual mesh count for further validation.
         *
         * @param id nonblank part identifier
         * @param source resource key resolved by the host
         * @param boneMappings source-local bone names mapped to target output names
         * @param hiddenMeshes non-negative indices excluded from the source geometry
         * @param matchBodyBones whether component bones may share same-named body bones
         * @param includeDynamics whether to include this component’s dynamics and IK definitions
         * @throws NullPointerException if the source key, either collection or a collection entry is null
         * @throws IllegalArgumentException if an ID or bone name is blank, or an index is negative
         */
        public Part {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("empty part name");
            Objects.requireNonNull(source, "source");
            boneMappings = Map.copyOf(boneMappings); hiddenMeshes = Set.copyOf(hiddenMeshes);
            for (var entry : boneMappings.entrySet()) {
                if (entry.getKey().isBlank() || entry.getValue().isBlank()) throw new IllegalArgumentException("empty bone name");
            }
            for (int index : hiddenMeshes) if (index < 0) throw new IllegalArgumentException("negative hidden mesh index");
        }
    }

    /**
     * Looks up sources in part order and only constructs the request after all lookups have succeeded. First unresolved source ends the pass.
     *
     * @param sources lookup returning a source model and revision, or null while that key is unpublished
     * @return the fully resolved request, or null while a requested source is unavailable
     * @throws IllegalArgumentException if a named source bone or excluded index does not exist in the resolved model
     */
    public ModelAssembly.Request resolve(Function<? super K, ModelAssembly.Source> sources) {
        List<ModelAssembly.Source> resolved = new ArrayList<>();
        for (Part<K> part : parts) {
            ModelAssembly.Source source = sources.apply(part.source());
            if (source == null) return null;
            resolved.add(source);
        }
        Part<K> body = parts.getFirst();
        ModelAssembly.Source first = resolved.getFirst();
        ModelAssemblyBuilder builder = new ModelAssemblyBuilder(body.id(), first.model(), first.revision(), part -> configure(body, part));
        for (int i = 1; i < parts.size(); i++) {
            Part<K> definition = parts.get(i); ModelAssembly.Source source = resolved.get(i);
            builder.part(definition.id(), source.model(), source.revision(), part -> configure(definition, part));
        }
        return builder.bindTolerance(bindTolerance).build();
    }

    private static void configure(Part<?> definition, ModelAssemblyBuilder.PartBuilder part) {
        definition.boneMappings().forEach(part::mapBone);
        part.matchBodyBones(definition.matchBodyBones()).includeDynamics(definition.includeDynamics())
                .hideMeshes(definition.hiddenMeshes().stream().mapToInt(Integer::intValue).toArray());
    }

    /**
     * Starts a recipe with an unmodified body reference.
     *
     * @param <K> host resource key type
     * @param bodyId identifier of the body part
     * @param source body resource key
     * @return a builder with body-bone matching and dynamics enabled by default
     */
    public static <K> Builder<K> builder(String bodyId, K source) { return new Builder<>(bodyId, source, part -> {}); }
    /**
     * Starts a recipe and immediately configures its body.
     *
     * @param <K> host resource key type
     * @param bodyId identifier of the body part
     * @param source body resource key
     * @param configure callback for the body’s per-part options
     * @return a builder containing the body definition
     */
    public static <K> Builder<K> builder(String bodyId, K source, Consumer<PartBuilder> configure) {
        return new Builder<>(bodyId, source, configure);
    }

    /**
     * Appends ordered resource-keyed definitions and snapshots them into a recipe on demand.
     *
     * @param <K> host resource key type
     */
    public static final class Builder<K> {
        private final List<Part<K>> parts = new ArrayList<>();
        private float tolerance = 1e-4f;
        private Builder(String id, K source, Consumer<PartBuilder> configure) { part(id, source, configure); }
        /**
         * Appends an unmodified component with same-name matching and dynamics enabled.
         *
         * @param id component identifier, checked for uniqueness when the recipe is built
         * @param source component resource key
         * @return this recipe builder
         */
        public Builder<K> part(String id, K source) { return part(id, source, part -> {}); }
        /**
         * Configures a component immediately, then validates and appends the new part.
         *
         * @param id component identifier, checked for uniqueness when the recipe is built
         * @param source component resource key
         * @param configure callback that describes this component
         * @return this recipe builder
         */
        public Builder<K> part(String id, K source, Consumer<PartBuilder> configure) {
            PartBuilder builder = new PartBuilder(); configure.accept(builder);
            parts.add(new Part<>(id, source, builder.mappings, builder.hidden, builder.match, builder.dynamics));
            return this;
        }
        /**
         * Sets the tolerance used when an assembly compares shared-bone bind transforms. The initial value is 0.0001.
         *
         * @param tolerance finite positive matrix tolerance, validated by build
         * @return this recipe builder
         */
        public Builder<K> bindTolerance(float tolerance) { this.tolerance = tolerance; return this; }
        /**
         * Creates a recipe from the current ordered list and bind tolerance.
         *
         * @return a validated recipe with its own part-list snapshot
         */
        public ModelAssemblyDefinition<K> build() { return new ModelAssemblyDefinition<>(parts, tolerance); }
    }

    /**
     * Collects name-based mappings, omitted geometry, and dynamics options inside a recipe callback.
     */
    public static final class PartBuilder {
        private final Map<String, String> mappings = new LinkedHashMap<>();
        private final Set<Integer> hidden = new LinkedHashSet<>();
        private final Map<String, Set<Integer>> regions = new LinkedHashMap<>();
        private boolean match = true, dynamics = true;
        /**
         * Records or replaces a mapping by source name. The source skeleton is inspected when the recipe resolves.
         *
         * @param source source-local bone name
         * @param target name to reuse in the output skeleton
         * @return this part configuration
         */
        public PartBuilder mapBone(String source, String target) { mappings.put(source, target); return this; }
        /**
         * Selects whether components automatically reuse compatible body bones having the same name.
         *
         * @param value true to enable matching, the default
         * @return this part configuration
         */
        public PartBuilder matchBodyBones(boolean value) { match = value; return this; }
        /**
         * Selects whether this part contributes its dynamics and IK.
         *
         * @param value true to include these definitions, the default
         * @return this part configuration
         */
        public PartBuilder includeDynamics(boolean value) { dynamics = value; return this; }
        /**
         * Adds mesh indices to the hidden set. Repeated indices are deduplicated.
         *
         * @param indices source indices; negative values fail when the part is created and upper bounds are checked on resolution
         * @return this part configuration
         */
        public PartBuilder hideMeshes(int... indices) { for (int index : indices) hidden.add(index); return this; }
        /**
         * Defines or replaces a local named set of mesh indices for later hide operations.
         *
         * @param name non-null local region name
         * @param indices mesh indices to associate with the region
         * @return this part configuration
         */
        public PartBuilder region(String name, int... indices) {
            Set<Integer> values = new LinkedHashSet<>(); for (int index : indices) values.add(index);
            regions.put(Objects.requireNonNull(name), values); return this;
        }
        /**
         * Immediately adds the current mesh indices of each named region to the hidden set. Redefining the region later does not retract those indices.
         *
         * @param names regions already defined in this callback
         * @return this part configuration
         * @throws IllegalArgumentException if a name has not been defined when this method is called
         */
        public PartBuilder hideRegions(String... names) {
            for (String name : names) {
                Set<Integer> values = regions.get(name);
                if (values == null) throw new IllegalArgumentException("unknown region: " + name);
                hidden.addAll(values);
            }
            return this;
        }
    }
}

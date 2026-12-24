package cn.kycraft.lattice.rendering.models.uml.loaders.assembly;

import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

import java.util.*;
import java.util.function.Consumer;

/** Constructs a cacheable assembly request; no GPU resources or mutable instance state are captured. */
public final class ModelAssemblyBuilder {
    private final List<ModelAssembly.Part> parts = new ArrayList<>();
    private float bindTolerance = 1e-4f;

    /**
     * Starts an assembly whose first part is the body.
     *
     * @param bodyId stable id of the body part
     * @param body source body model
     * @param revision caller-managed resource revision
     */
    public ModelAssemblyBuilder(String bodyId, Model body, long revision) {
        this(bodyId, body, revision, part -> {});
    }

    /**
     * Configures the first part, which supplies the body skeleton, before accepting additional components.
     *
     * @param bodyId nonblank body part ID
     * @param body source body model
     * @param revision caller-managed revision of this model resource
     * @param configure callback invoked synchronously before the part is added
     * @throws NullPointerException if the body or configure callback is null
     */
    public ModelAssemblyBuilder(String bodyId, Model body, long revision, Consumer<PartBuilder> configure) {
        part(bodyId, body, revision, configure);
    }

    /**
     * Appends a component with automatic same-name bone matching and dynamics enabled.
     *
     * @param id nonblank part ID, checked for uniqueness when the request is built
     * @param model source geometry and rig in the body’s bind coordinate space
     * @param revision caller-managed revision of this model resource
     * @return this builder
     */
    public ModelAssemblyBuilder part(String id, Model model, long revision) {
        return part(id, model, revision, part -> {});
    }

    /**
     * Builds one part immediately after running the callback. This part is appended only after the callback and part checks complete.
     *
     * @param id nonblank part ID, checked for uniqueness when the request is built
     * @param model source geometry and rig in the body’s bind coordinate space
     * @param revision caller-managed revision of this model resource
     * @param configure callback invoked synchronously before the part is added
     * @return this builder
     * @throws NullPointerException if the model or callback is null
     * @throws IllegalArgumentException if the part has invalid mappings, hidden meshes or named regions
     */
    public ModelAssemblyBuilder part(String id, Model model, long revision, Consumer<PartBuilder> configure) {
        PartBuilder builder = new PartBuilder(id, model, revision);
        Objects.requireNonNull(configure, "configure").accept(builder);
        parts.add(builder.build());
        return this;
    }

    /**
     * Sets the tolerance for comparing absolute bind matrices of bones that share an output bone. The initial tolerance is 0.0001.
     *
     * @param tolerance finite positive matrix tolerance, checked when the request is built
     * @return this builder
     */
    public ModelAssemblyBuilder bindTolerance(float tolerance) { bindTolerance = tolerance; return this; }
    /**
     * Snapshots the current parts and tolerance into a reusable request.
     *
     * @return an immutable request containing the current part list
     * @throws IllegalArgumentException if IDs repeat, the body specifies bone aliases, or the bind tolerance is invalid
     */
    public ModelAssembly.Request build() { return new ModelAssembly.Request(parts, bindTolerance); }
    /**
     * Assembles the current request with the standard assembler each time.
     *
     * @return the resulting shared model and its source mappings
     */
    public ModelAssembly assemble() { return ModelAssembler.standard().assemble(build()); }
    /**
     * Resolves the current request using the supplied cache and its configured assembler.
     *
     * @param cache cache whose limits and assembler govern this request
     * @return the matching cached result or a newly assembled model
     */
    public ModelAssembly assemble(ModelAssemblyCache cache) { return cache.getOrAssemble(build()); }

    /** Per-part configuration for bone mapping, hidden geometry and dynamics inclusion. */
    public static final class PartBuilder {
        private final String id;
        private final Model model;
        private final long revision;
        private final Map<Bone, String> mappings = new LinkedHashMap<>();
        private final Set<Integer> hidden = new LinkedHashSet<>();
        private final Map<String, Set<Integer>> regions = new LinkedHashMap<>();
        private final Set<String> hiddenRegions = new LinkedHashSet<>();
        private boolean matchBodyBones = true, includeDynamics = true;

        private PartBuilder(String id, Model model, long revision) {
            this.id = id; this.model = Objects.requireNonNull(model); this.revision = revision;
        }

        /**
         * Resolves the source name now and records an explicit mapping to an existing output bone.
         *
         * @param source bone name in this source model
         * @param target name of a previously available output bone with a compatible bind transform
         * @return this part configuration
         * @throws IllegalArgumentException if the source skeleton has no bone with this name
         */
        public PartBuilder mapBone(String source, String target) {
            Bone bone = model.getSkeleton().getBoneMap().get(source);
            if (bone == null) throw new IllegalArgumentException("unknown source bone: " + source);
            return mapBone(bone, target);
        }
        /**
         * Assigns or replaces the explicit mapping for one source bone. Membership and target-name validity are checked when the callback completes.
         *
         * @param source bone object from this part’s skeleton
         * @param target name of the output bone to reuse
         * @return this part configuration
         */
        public PartBuilder mapBone(Bone source, String target) { mappings.put(source, target); return this; }
        /**
         * Selects automatic same-name body-bone matching for component bones without an explicit mapping.
         *
         * @param enabled true for automatic matching, the default
         * @return this part configuration
         */
        public PartBuilder matchBodyBones(boolean enabled) { matchBodyBones = enabled; return this; }
        /**
         * Selects whether this part contributes its physics and IK definitions.
         *
         * @param enabled true to include those definitions, the default
         * @return this part configuration
         */
        public PartBuilder includeDynamics(boolean enabled) { includeDynamics = enabled; return this; }
        /**
         * Adds zero-based source mesh indices to the hidden set. Repeated indices have the same effect as one.
         *
         * @param indices source indices to exclude; their bounds are checked when the part is built
         * @return this part configuration
         */
        public PartBuilder hideMeshes(int... indices) { for (int index : indices) hidden.add(index); return this; }
        /**
         * Defines or replaces a named group of source mesh indices for this callback.
         *
         * @param name local region name
         * @param indices source mesh indices belonging to the region
         * @return this part configuration
         * @throws NullPointerException if the name or indices array is null
         */
        public PartBuilder region(String name, int... indices) {
            Set<Integer> meshes = new LinkedHashSet<>();
            for (int index : indices) meshes.add(index);
            regions.put(Objects.requireNonNull(name), meshes);
            return this;
        }
        /**
         * Requests removal of the named regions. The names resolve when the part is built, so definitions may also follow this call in the same callback.
         *
         * @param names region names to exclude from the component
         * @return this part configuration
         * @throws NullPointerException if the names array or one of its names is null
         */
        public PartBuilder hideRegions(String... names) { hiddenRegions.addAll(List.of(names)); return this; }

        private ModelAssembly.Part build() {
            for (String name : hiddenRegions) {
                Set<Integer> indices = regions.get(name);
                if (indices == null) throw new IllegalArgumentException("unknown region in " + id + ": " + name);
                hidden.addAll(indices);
            }
            return new ModelAssembly.Part(id, new ModelAssembly.Source(model, revision), mappings, hidden,
                    matchBodyBones, includeDynamics);
        }
    }
}

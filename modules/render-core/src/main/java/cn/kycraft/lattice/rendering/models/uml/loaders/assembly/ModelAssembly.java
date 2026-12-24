package cn.kycraft.lattice.rendering.models.uml.loaders.assembly;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.AnimationSampler;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.types.MorphType;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;

import java.util.*;

/**
 * The shared model produced by an assembly and the mappings from each input part into it.
 *
 * @param model assembled shared CPU model
 * @param request request that produced this result
 * @param parts per-part mappings copied in the iteration order of the supplied map
 */
public record ModelAssembly(Model model, Request request, Map<String, Remap> parts) {
    /**
     * Retains the model and request and copies the remap index into an unmodifiable, insertion-ordered map.
     *
     * @param model assembled shared CPU model
     * @param request request that produced this result
     * @param parts per-part mappings copied in the iteration order of the supplied map
     * @throws NullPointerException if the model, request or parts map is null
     */
    public ModelAssembly {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(request, "request");
        parts = Collections.unmodifiableMap(new LinkedHashMap<>(parts));
    }

    /**
     * Looks up a component’s source-to-assembly mapping.
     *
     * @param id part ID in the request
     * @return the mapping for this part
     * @throws IllegalArgumentException if no non-null mapping exists for that ID
     */
    public Remap part(String id) {
        Remap remap = parts.get(id);
        if (remap == null) throw new IllegalArgumentException("unknown assembly part: " + id);
        return remap;
    }

    /**
     * Identifies one version of a source resource independently of its original format.
     *
     * @param model source model compared by object identity
     * @param revision host-managed revision; a changed revision creates a distinct cache key
     */
    public record Source(Model model, long revision) {
        /**
         * Records the source instance and the revision supplied by its owner.
         *
         * @param model source model compared by object identity
         * @param revision host-managed revision; a changed revision creates a distinct cache key
         * @throws NullPointerException if the model is null
         */
        public Source { Objects.requireNonNull(model, "model"); }
        /**
         * Compares the model by reference and the revision by numerical value.
         *
         * @param other candidate source key
         * @return true if the same model object and revision are represented
         */
        @Override public boolean equals(Object other) {
            return other instanceof Source source && model == source.model && revision == source.revision;
        }
        /**
         * Combines the model’s identity hash with the revision.
         *
         * @return the hash for this source key
         */
        @Override public int hashCode() { return 31 * System.identityHashCode(model) + Long.hashCode(revision); }
    }

    /**
     * Specifies one source and how its bind-space geometry and rig participate in the assembly. The first part is the body.
     *
     * @param id nonblank part ID unique within a request
     * @param source model and revision supplied by the resource owner
     * @param boneMappings source bone objects mapped to names of output bones
     * @param hiddenMeshes zero-based indices of source meshes omitted during assembly
     * @param matchBodyBones whether component bones with matching names may share body bones
     * @param includeDynamics whether the standard assembler imports this part’s dynamics and IK definitions
     */
    public record Part(String id, Source source, Map<Bone, String> boneMappings,
                       Set<Integer> hiddenMeshes, boolean matchBodyBones, boolean includeDynamics) {
        /**
         * Copies the mappings and hidden-index set and validates their entries against this source model.
         *
         * @param id nonblank part ID unique within a request
         * @param source model and revision supplied by the resource owner
         * @param boneMappings source bone objects mapped to names of output bones
         * @param hiddenMeshes zero-based indices of source meshes omitted during assembly
         * @param matchBodyBones whether component bones with matching names may share body bones
         * @param includeDynamics whether the standard assembler imports this part’s dynamics and IK definitions
         * @throws NullPointerException if the source or a copied collection or its entries are null
         * @throws IllegalArgumentException if the ID or a target name is blank, a mapped bone is foreign, or a mesh index is out of range
         */
        public Part {
            if (id == null || id.isBlank()) throw new IllegalArgumentException("empty part name");
            Objects.requireNonNull(source, "source");
            boneMappings = Map.copyOf(boneMappings);
            hiddenMeshes = Set.copyOf(hiddenMeshes);
            Set<Bone> bones = Set.of(source.model().getBones());
            for (var mapping : boneMappings.entrySet()) {
                if (!bones.contains(mapping.getKey()) || mapping.getValue().isBlank()) {
                    throw new IllegalArgumentException("invalid bone mapping in " + id);
                }
            }
            for (int index : hiddenMeshes) {
                if (index < 0 || index >= source.model().getMeshes().length) {
                    throw new IllegalArgumentException("invalid hidden mesh index in " + id + ": " + index);
                }
            }
        }
    }

    /**
     * Describes a complete assembly, including its ordered part definitions and shared-bone bind tolerance.
     *
     * @param parts ordered parts, with the body first
     * @param bindTolerance finite positive tolerance for comparing absolute bind matrices when sharing bones
     */
    public record Request(List<Part> parts, float bindTolerance) {
        /**
         * Snapshots the part list and validates its body and part identities.
         *
         * @param parts ordered parts, with the body first
         * @param bindTolerance finite positive tolerance for comparing absolute bind matrices when sharing bones
         * @throws NullPointerException if parts or an entry is null
         * @throws IllegalArgumentException if there is no body, IDs repeat, the body specifies bone aliases, or the tolerance is invalid
         */
        public Request {
            parts = List.copyOf(parts);
            if (parts.isEmpty() || !Float.isFinite(bindTolerance) || bindTolerance <= 0) {
                throw new IllegalArgumentException("assembly needs a body and a positive bind tolerance");
            }
            Set<String> names = new HashSet<>();
            for (Part part : parts) if (!names.add(part.id())) throw new IllegalArgumentException("duplicate part: " + part.id());
            if (!parts.getFirst().boneMappings().isEmpty()) throw new IllegalArgumentException("body bones cannot be aliased");
        }
    }

    /**
     * Qualifies a component’s morph identifier so other components may retain the same local names.
     *
     * @param part part namespace
     * @param original original source-local morph identifier
     */
    public record PartMorphId(String part, Object original) {
        /**
         * Pairs the namespace with its original morph identifier.
         *
         * @param part part namespace
         * @param original original source-local morph identifier
         * @throws NullPointerException if either component is null
         */
        public PartMorphId { Objects.requireNonNull(part); Objects.requireNonNull(original); }
    }

    /**
     * Projects one source model’s geometry, rig, animation and morph identities onto the assembled model.
     */
    public interface Remap {
        /**
         * Identifies the part owning these conversions.
         *
         * @return the exact request part ID
         */
        String id();
        /**
         * Identifies the original resource whose elements these methods accept.
         *
         * @return the source model
         */
        Model source();
        /**
         * Resolves the output bone, including any compatible body bone shared by this part.
         *
         * @param source bone belonging to this part
         * @return the assembled bone
         * @throws IllegalArgumentException if the standard assembler has no mapping for this bone
         */
        Bone bone(Bone source);
        /**
         * Looks up a vertex copied with visible source geometry.
         *
         * @param source original vertex
         * @return the assembled vertex, or null if no output vertex was retained
         */
        Vertex vertex(Vertex source);
        /**
         * Looks up a mesh copied with visible source geometry.
         *
         * @param source original mesh
         * @return the assembled mesh, or null if the mesh was hidden or not mapped
         */
        Mesh mesh(Mesh source);
        /**
         * Locates the output material associated with one source material.
         *
         * @param source material from this part
         * @return the assembled material
         * @throws IllegalArgumentException if the standard assembler has no mapping for the source material
         */
        Material material(Material source);
        /**
         * Projects a morph identifier into the assembly namespace.
         *
         * @param source source-local morph ID
         * @return the original ID for the body, or a part-qualified ID for a component
         */
        Object morphId(Object source);
        /**
         * Resolves an animation’s source bone name through this part’s bone map.
         *
         * @param source source-local bone name
         * @return the selected output name, or the original name for an unlisted bone
         */
        String boneName(String source);
        /**
         * Maps an IK name into the assembled rig, honoring resolved aliases first.
         *
         * @param source source-local IK name
         * @return the mapped name or its body/component namespace fallback
         */
        String ikName(String source);
        /**
         * Qualifies a source animation name for the assembled animation library.
         *
         * @param source source animation name
         * @return the body name unchanged or the component ID followed by a slash and the name
         */
        String animationName(String source);
        /**
         * Qualifies a source anchor name for the assembled skeleton.
         *
         * @param source source-local anchor name
         * @return the body name unchanged or the component ID followed by a slash and the name
         */
        String anchorName(String source);
        /**
         * Maps a part-local rigid-body index into assembled physics data.
         *
         * @param sourceIndex index in the source part’s dynamics
         * @return the assembled index, or -1 when this part excludes dynamics
         * @throws IllegalArgumentException if dynamics are enabled and the source index is out of range
         */
        int rigidBodyIndex(int sourceIndex);
        /**
         * Builds an output-space pose by remapping bone transforms/visibility, morphs, IK switches and material frames.
         *
         * @param source pose sampled in this part’s source coordinates and identifiers
         * @return an assembled pose containing the resolved channels
         */
        Pose pose(Pose source);
        /**
         * Resolves a source morph through the configured remapper; the standard assembly memoizes each source definition by identity.
         *
         * @param source source-local morph definition
         * @return the remapped morph, or null if its contribution is omitted
         * @throws IllegalArgumentException if the standard assembly encounters a cyclic morph dependency
         */
        MorphType<?, ?, ?> morph(MorphType<?, ?, ?> source);
        /**
         * Adapts a sampler to remap its output poses while forwarding its data, duration and optional expression namespace.
         *
         * @param <T> source sampler data type
         * @param source sampler that produces poses for this input part
         * @return a sampler that produces poses for the assembled model
         */
        <T> AnimationSampler<T> sampler(AnimationSampler<T> source);
    }
}

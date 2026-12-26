package cn.kycraft.lattice.rendering.models.uml.dynamic.morph;

import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.holder.GroupMorph;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.types.*;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import lombok.Getter;
import org.jetbrains.annotations.Nullable;

import java.util.*;

/**
 * Indexes the morph definitions and weighted groups for a model. Registration order selects the first definition returned for an identifier; one identifier may drive several definitions together. A {@link MorphInstance} holds playback inputs and computed results separately.
 *
 * @param <IdType> identifier shared by definitions, groups, and activation calls
 */
@Getter
public class Morph<IdType> {

    /**
     * Model whose geometry, bones and materials the registered definitions target.
     */
    protected final Model model;

    /**
     * First definition registered per identifier.
     */
    protected final Map<IdType, MorphType<?, ?, IdType>> morphMap;
    /**
     * All definitions per identifier, in registration order.
     */
    protected final Map<IdType, List<MorphType<?, ?, IdType>>> morphsById;
    /**
     * Groups keyed separately from individual definitions.
     */
    protected final Map<IdType, GroupMorph<IdType>> groupMorphs;
    /**
     * Definitions indexed by the vertex they affect.
     */
    protected final Map<Vertex, Set<MorphType<Vertex, ?, IdType>>> vertexMorphs;
    /**
     * Definitions indexed by the mesh they affect.
     */
    protected final Map<Mesh, Set<MorphType<Mesh, ?, IdType>>> meshMorphs;
    /**
     * Definitions indexed by the bone they affect.
     */
    protected final Map<Bone, Set<MorphType<Bone, ?, IdType>>> boneMorphs;
    /**
     * Definitions indexed by the material they affect.
     */
    protected final Map<Material, Set<MorphType<Material, ?, IdType>>> materialMorphs;

    /**
     * Next ordinal assigned by this registry to a definition whose ordinal is still negative.
     */
    protected int morphTypeCounter;

    /**
     * Creates an empty registry associated with the supplied model.
     *
     * @param model model providing the target elements
     */
    public Morph(Model model) {
        this.model = model;
        this.morphMap = new HashMap<>();
        this.morphsById = new HashMap<>();
        this.groupMorphs = new HashMap<>();
        this.vertexMorphs = new HashMap<>();
        this.meshMorphs = new HashMap<>();
        this.boneMorphs = new HashMap<>();
        this.materialMorphs = new HashMap<>();
    }

    /**
     * Appends a definition to the identifier’s list and indexes it by target. A definition with a negative ordinal receives the next local ordinal; one already indexed retains its ordinal. A flip definition is indexed by its referenced target.
     *
     * @param id activation identifier, shared by every definition in its list
     * @param morph definition to register
     */
    @SuppressWarnings("unchecked")
    public void addMorph(IdType id, MorphType<?, ?, IdType> morph) {
        if (morph.getMorphTypeIndex() < 0) {
            morph.setMorphTypeIndex(morphTypeCounter++);
        }
        morphMap.putIfAbsent(id, morph);
        morphsById.computeIfAbsent(id, ignored -> new ArrayList<>()).add(morph);
        Object original = morph instanceof FlipMorph<?> flip
                ? flip.getReferenceMorph().getOriginal()
                : morph.getOriginal();
        registerByOriginal(original, morph);
    }

    @SuppressWarnings("unchecked")
    private void registerByOriginal(Object original, MorphType<?, ?, IdType> morph) {
        if (original instanceof Vertex v)
            vertexMorphs.computeIfAbsent(v, k -> new HashSet<>())
                    .add((MorphType<Vertex, ?, IdType>) morph);
        else if (original instanceof Mesh m)
            meshMorphs.computeIfAbsent(m, k -> new HashSet<>())
                    .add((MorphType<Mesh, ?, IdType>) morph);
        else if (original instanceof Bone b)
            boneMorphs.computeIfAbsent(b, k -> new HashSet<>())
                    .add((MorphType<Bone, ?, IdType>) morph);
        else if (original instanceof Material mat)
            materialMorphs.computeIfAbsent(mat, k -> new HashSet<>())
                    .add((MorphType<Material, ?, IdType>) morph);
    }

    /**
     * Stores the group under the given identifier, replacing the prior group for that key. The list of individual definitions at that identifier is retained.
     *
     * @param id group activation identifier
     * @param group group of weighted child holders
     */
    public void addGroup(IdType id, GroupMorph<IdType> group) { groupMorphs.put(id, group); }

    /**
     * Returns the number of definition ordinals assigned by this registry. Newly constructed instances use it for their indexed activation arrays.
     *
     * @return next ordinal this registry will assign
     */
    public int morphTypeCount() { return morphTypeCounter; }

    /**
     * Looks up the first individual definition registered with an identifier.
     *
     * @param id definition identifier
     * @return first registered definition, or {@code null} if the identifier has none
     */
    @Nullable public MorphType<?, ?, IdType> getMorph(IdType id) { return morphMap.get(id); }
    /**
     * Looks up all individual definitions with an identifier. For an existing identifier the returned list is the registry’s live list in registration order; an absent identifier returns an immutable empty list.
     *
     * @param id definition identifier
     * @return definitions for the identifier
     */
    public List<MorphType<?, ?, IdType>> getMorphs(IdType id) {
        return morphsById.getOrDefault(id, List.of());
    }
    /**
     * Looks up a named group independently of the individual-definition list.
     *
     * @param id group identifier
     * @return most recently stored group at that key, or {@code null} if absent
     */
    @Nullable public GroupMorph<IdType> getGroup(IdType id)    { return groupMorphs.get(id); }
}

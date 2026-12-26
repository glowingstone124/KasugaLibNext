package cn.kycraft.lattice.rendering.models.uml.dynamic.morph;

import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.blender.BlenderType;
import cn.kycraft.lattice.rendering.models.uml.backend.ElementChanges;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.holder.GroupMorph;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.holder.IMorphHolder;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.results.*;
import cn.kycraft.lattice.rendering.models.uml.dynamic.morph.types.*;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.Model;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Mesh;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Material;
import cn.kycraft.lattice.rendering.models.uml.structure.material.Sprite;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.*;

/**
 * Evaluates morphs against one model using instance-local activation inputs, dirty masks and reusable results. Set inputs, call {@link #update()}, and read the blended geometry or material values into caller-owned destinations.
 *
 * @param <IdType> identifier used by the associated morph registry
 */
@Getter
public class MorphInstance<IdType> {

    /**
     * Shared definition registry whose target indices correspond to this model.
     */
    protected final Morph<IdType> morph;

    /**
     * Current activation value per ordinal captured by this instance.
     */
    protected final float[] activeValues;
    /**
     * Current displacement multiplier per captured ordinal, paired with the activation value.
     */
    protected final float[] activeFactors;

    /**
     * Activation value and multiplier pairs for definitions whose ordinal falls outside the instance arrays.
     */
    protected final Map<MorphType<?, ?, IdType>, Float[]> unindexedFactors;

    // ── Model element arrays (direct references, no copy) ──────────
    /**
     * Vertex array shared with the model and indexed by its construction-time order.
     */
    protected final Vertex[] vertices;
    /**
     * Mesh array shared with the model; indices address the mesh masks.
     */
    protected final Mesh[] meshes;
    /**
     * Bone array shared with the model; bone indices address the update masks.
     */
    protected final Bone[] bones;
    /**
     * Material array shared with the model’s indexed material set.
     */
    protected final Material[] materials;

    // ── Forward index (element → array index) ─────────────────────
    /**
     * Model mesh to its position in the shared mesh array.
     */
    protected final Map<Mesh, Integer> meshIndex;
    /**
     * Model material to its position in the shared material array.
     */
    protected final Map<Material, Integer> materialIndex;

    // ── Dirty tracking (BitSet) ────────────────────────────────────
    /**
     * Indices of vertices waiting for evaluation.
     */
    protected final BitSet dirtyVertices;
    /**
     * Indices of meshes waiting for change recording.
     */
    protected final BitSet dirtyMeshes;
    /**
     * Indices of bones waiting for evaluation.
     */
    protected final BitSet dirtyBones;
    /**
     * Indices of materials waiting for evaluation.
     */
    protected final BitSet dirtyMaterials;

    // ── Last-updated (BitSet) ─────────────────────────────────────
    /**
     * Accumulated indices of vertices reported as updated since the last clear of the last-updated masks.
     */
    protected final BitSet lastUpdatedVertices;
    /**
     * Accumulated indices of bones reported as updated since the last clear of the last-updated masks.
     */
    protected final BitSet lastUpdatedBones;
    /**
     * Accumulated indices of meshes reported as updated since the last clear of the last-updated masks.
     */
    protected final BitSet lastUpdatedMeshes;
    /**
     * Accumulated indices of materials reported as updated since the last clear of the last-updated masks.
     */
    protected final BitSet lastUpdatedMaterials;
    /**
     * Independent versioned histories for vertex and material slots. Readers retain their own cursor; clearing the local masks does not consume either history.
     */
    protected final ElementChanges vertexChanges, materialChanges;

    // ── Morph results (index arrays for the hot per-vertex render path) ──
    /**
     * Reusable per-vertex results keyed by vertex index; slots are populated when first evaluated.
     */
    protected final VertexResult[] vertexResults;
    /**
     * Per-vertex sets captured from the registry at instance construction; slots without a set start empty.
     */
    protected final Set<MorphType<Vertex, ?, IdType>>[] vertexMorphsByIndex;
    /**
     * Reusable local transform results for evaluated bones.
     */
    protected final Map<Bone, BoneResult> boneResults;
    /**
     * Mesh results visible to readers; the current update path records changed mesh indices separately.
     */
    protected final Map<Mesh, MeshResult> meshResults;
    /**
     * Reusable frame, color and lighting results for evaluated materials.
     */
    protected final Map<Material, MaterialResult> materialResults;
    /**
     * Latest evaluated local morph transform per bone; a reset or inactive result can produce a null transform.
     */
    protected final Map<Bone, Transform> transformCache;

    /**
     * Mapping setting retained for callers, initially {@code 0b1011}. The evaluator records changes from its per-element dirty masks.
     */
    @Setter
    protected byte resultMappingType;

    /**
     * Creates instance-local inputs and result caches over the model’s shared element arrays. The constructor assigns each vertex its array index and captures the current definition ordinal count and per-vertex sets.
     *
     * @param morph registry for the model, with its vertex definitions prepared
     */
    public MorphInstance(Morph<IdType> morph) {
        this.morph = morph;
        this.activeValues = new float[morph.morphTypeCount()];
        this.activeFactors = new float[morph.morphTypeCount()];
        this.unindexedFactors = new HashMap<>();
        this.transformCache = new HashMap<>();

        Model model = morph.getModel();
        this.vertices = model.getVertices();
        this.meshes = model.getMeshes();
        this.bones = model.getBones();
        this.materials = model.getMaterialSet().getMaterials();

        int vc = vertices.length,
                mc = meshes.length,
                bc = bones.length,
                mac = materials.length;

        this.meshIndex = new HashMap<>(mc);
        for (int i = 0; i < mc; i++) meshIndex.put(meshes[i], i);
        this.materialIndex = new HashMap<>(mac);
        for (int i = 0; i < mac; i++) materialIndex.put(materials[i], i);

        this.dirtyVertices = new BitSet(vc);
        this.dirtyMeshes = new BitSet(mc);
        this.dirtyBones = new BitSet(bc);
        this.dirtyMaterials = new BitSet(mac);

        this.lastUpdatedVertices = new BitSet(vc);
        this.lastUpdatedBones = new BitSet(bc);
        this.lastUpdatedMeshes = new BitSet(mc);
        this.lastUpdatedMaterials = new BitSet(mac);
        this.vertexChanges = new ElementChanges(vc);
        this.materialChanges = new ElementChanges(mac);

        this.vertexResults = new VertexResult[vc];
        this.boneResults = new HashMap<>();
        this.meshResults = new HashMap<>();
        this.materialResults = new HashMap<>();

        @SuppressWarnings("unchecked")
        Set<MorphType<Vertex, ?, IdType>>[] vmb = new Set[vc];
        for (int i = 0; i < vc; i++) {
            vertices[i].setIndex(i);
            vmb[i] = morph.getVertexMorphs().get(vertices[i]);
        }
        this.vertexMorphsByIndex = vmb;

        this.resultMappingType = (byte) 0b1011;
    }

    // ── Activation ────────────────────────────────────────────────

    /**
     * Applies normalized activation using a displacement multiplier of one. Named groups take precedence over direct definitions.
     *
     * @param id group or definition identifier
     * @param value activation to clamp into the unit interval
     * @return whether a definition or a child prototype accepted the input
     */
    public boolean activateMorph(IdType id, float value) { return activateMorph(id, value, 1F); }

    /**
     * Sets full activation and applies a finite signed displacement multiplier to each individual definition registered under the identifier. This lookup addresses individual definitions rather than expanding a named group.
     *
     * @param id individual-definition identifier
     * @param weight signed displacement multiplier, which may exceed one in magnitude
     * @return whether the identifier has individual definitions
     * @throws IllegalArgumentException if the weight is infinite or NaN
     */
    public boolean activateWeight(IdType id, float weight) {
        if (!Float.isFinite(weight)) throw new IllegalArgumentException("Morph weight must be finite");
        List<MorphType<?, ?, IdType>> definitions = morph.getMorphs(id);
        if (definitions.isEmpty()) return false;
        for (MorphType<?, ?, IdType> definition : definitions) applySingle(definition, 1f, weight);
        return true;
    }

    /**
     * Applies clamped activation to a named group, or otherwise to all individual definitions with that identifier. Nested group factors multiply; a directly registered flip addresses its reference with one minus the clamped activation. A matched definition may accept an unchanged input without setting a dirty bit.
     *
     * @param id group or definition identifier
     * @param value activation to clamp into the unit interval
     * @param factor displacement multiplier applied to the activation
     * @return whether at least one definition or group prototype accepted the input
     */
    @SuppressWarnings("unchecked")
    public boolean activateMorph(IdType id, float value, float factor) {
        GroupMorph<IdType> group = morph.getGroup(id);
        if (group != null) return activateGroup(group, Math.clamp(value, 0f, 1f), factor);

        List<MorphType<?, ?, IdType>> definitions = morph.getMorphs(id);
        if (definitions.isEmpty()) return false;
        float v = Math.clamp(value, 0f, 1f);
        boolean applied = false;
        for (MorphType<?, ?, IdType> mt : definitions) {
            if (mt instanceof FlipMorph<?> flip) {
                applied |= applySingle((MorphType<?, ?, IdType>) flip.getReferenceMorph(), 1f - v, factor);
            } else {
                applied |= applySingle(mt, v, factor);
            }
        }
        return applied;
    }

    @SuppressWarnings("unchecked")
    private boolean activateGroup(GroupMorph<IdType> group, float value, float factor) {
        boolean any = false;
        for (IMorphHolder<?, IdType> h : group.getSubHolders()) {
            Float f = group.getFactors().get(h);
            if (f == null) f = 1F;
            if (h.isGroup()) any |= activateGroup((GroupMorph<IdType>) h, value, f * factor);
            else {
                MorphType<?, ?, IdType> proto = (MorphType<?, ?, IdType>) h.getMorphPrototype();
                if (proto != null) any |= applySingle(proto, value, f * factor);
            }
        }
        return any;
    }

    /**
     * Applies zero normalized activation with a unit multiplier through the same group and flip rules as activation.
     *
     * @param id group or definition identifier
     */
    public void deactivateMorph(IdType id) { activateMorph(id, 0F, 1F); }

    /**
     * For each source identifier, replays the first positive stored activation and its multiplier through the target’s normal named activation path. Other target inputs and already computed results are retained until explicitly changed.
     *
     * @param target destination instance with corresponding named definitions
     */
    public void copyInputsTo(MorphInstance<IdType> target) {
        morph.getMorphsById().forEach((id, definitions) -> {
            for (var definition : definitions) {
                float value = factorValue(definition);
                if (value > 0) { target.activateMorph(id, value, factorFactor(definition)); break; }
            }
        });
    }
    /**
     * Applies zero normalized activation with the given multiplier through the same group and flip rules as activation.
     *
     * @param id group or definition identifier
     * @param factor displacement multiplier passed to the matching definitions
     */
    public void deactivateMorph(IdType id, float factor) { activateMorph(id, 0F, factor); }

    private static final float MORPH_EPSILON = 1e-4f;

    /**
     * Writes one MorphType's activation value/factor, skipping the dirty-marking (and thus the whole
     * per-vertex recompute) when nothing changed since the last frame — the dominant cost for looping
     * clips whose morph values plateau. Registered types go through flat arrays; unregistered ones
     * (arbitrary group prototypes) fall back to a small map with identical semantics.
     */
    private boolean applySingle(MorphType<?, ?, IdType> mt, float value, float factor) {
        int idx = mt.getMorphTypeIndex();
        if (idx >= 0 && idx < activeValues.length) {
            if (Math.abs(activeValues[idx] - value) < MORPH_EPSILON
                    && Math.abs(activeFactors[idx] - factor) < MORPH_EPSILON) {
                return true;
            }
            activeValues[idx] = value;
            activeFactors[idx] = factor;
        } else {
            Float[] cur = unindexedFactors.get(mt);
            if (cur != null && Math.abs(cur[0] - value) < MORPH_EPSILON
                    && Math.abs(cur[1] - factor) < MORPH_EPSILON) {
                return true;
            }
            unindexedFactors.put(mt, new Float[]{value, factor});
        }
        markDirty(mt.getOriginal());
        return true;
    }

    /** Activation value for a MorphType (0 = inactive), array-backed on the hot path. */
    private float factorValue(MorphType<?, ?, IdType> mt) {
        int idx = mt.getMorphTypeIndex();
        if (idx >= 0 && idx < activeValues.length) return activeValues[idx];
        Float[] fallback = unindexedFactors.get(mt);
        return fallback == null ? 0f : fallback[0];
    }

    /** Activation factor for a MorphType (multiplier on the value). */
    private float factorFactor(MorphType<?, ?, IdType> mt) {
        int idx = mt.getMorphTypeIndex();
        if (idx >= 0 && idx < activeFactors.length) return activeFactors[idx];
        Float[] fallback = unindexedFactors.get(mt);
        return fallback == null ? 1f : fallback[1];
    }

    private void markDirty(Object original) {
        if (original instanceof Vertex v) {
            int idx = v.getIndex();
            if (idx >= 0) dirtyVertices.set(idx);
        } else if (original instanceof Mesh m) {
            Integer idx = meshIndex.get(m);
            if (idx != null) dirtyMeshes.set(idx);
        } else if (original instanceof Bone b) {
            dirtyBones.set(b.getIndex());
        } else if (original instanceof Material mat) {
            Integer idx = materialIndex.get(mat);
            if (idx != null) dirtyMaterials.set(idx);
        }
    }

    // ── Result accessors ──────────────────────────────────────────

    /**
     * Reads the stored result for a model vertex.
     *
     * @param v model vertex to look up
     * @return the reusable result, or {@code null} if the vertex index is out of the result array or no result has been allocated at that index
     */
    @Nullable public VertexResult getVertexResult(Vertex v) { return resultAt(v); }
    /**
     * Reads the stored result for a model bone.
     *
     * @param b model bone to look up
     * @return the reusable result, or {@code null} if that bone has no result entry
     */
    @Nullable public BoneResult getBoneResult(Bone b) { return boneResults.get(b); }
    /**
     * Reads the stored result for a model mesh.
     *
     * @param m model mesh to look up
     * @return the reusable result, or {@code null} if that mesh has no supplied result entry; the update path records mesh changes by index
     */
    @Nullable public MeshResult getMeshResult(Mesh m) { return meshResults.get(m); }
    /**
     * Reads the stored result for a model material.
     *
     * @param m model material to look up
     * @return the reusable result, or {@code null} if that material has no result entry
     */
    @Nullable public MaterialResult getMaterialResult(Material m) { return materialResults.get(m); }
    /**
     * Looks up the last local transform cached by bone evaluation.
     *
     * @param b model bone to look up
     * @return its cached transform, or {@code null} when no transform is present
     */
    @Nullable public Transform getCachedTransform(Bone b) { return transformCache.get(b); }

    /**
     * Clears the cached bone-transform lookup while retaining the bone result objects, activation inputs and dirty masks.
     */
    public void clearTransformCache() {
        transformCache.clear();
    }

    /**
     * Checks the pending vertex mask at an index.
     *
     * @param index nonnegative index in the model’s vertex array
     * @return whether the pending bit is set
     * @throws IndexOutOfBoundsException if the index is negative
     */
    public boolean isVertexDirtyAt(int index) { return dirtyVertices.get(index); }
    /**
     * Checks the pending bone mask at an index.
     *
     * @param index nonnegative index in the model’s bone array
     * @return whether the pending bit is set
     * @throws IndexOutOfBoundsException if the index is negative
     */
    public boolean isBoneDirtyAt(int index)    { return dirtyBones.get(index); }
    /**
     * Checks the pending mesh mask at an index.
     *
     * @param index nonnegative index in the model’s mesh array
     * @return whether the pending bit is set
     * @throws IndexOutOfBoundsException if the index is negative
     */
    public boolean isMeshDirtyAt(int index)    { return dirtyMeshes.get(index); }
    /**
     * Checks the pending material mask at an index.
     *
     * @param index nonnegative index in the model’s material array
     * @return whether the pending bit is set
     * @throws IndexOutOfBoundsException if the index is negative
     */
    public boolean isMaterialDirtyAt(int index){ return dirtyMaterials.get(index); }

    // ── Dirty queries ─────────────────────────────────────────────

    /**
     * Checks for pending vertex, mesh, bone or material work.
     *
     * @return whether any of the four pending masks is nonempty
     */
    public boolean isDirty() {
        return !dirtyVertices.isEmpty() || !dirtyBones.isEmpty()
                || !dirtyMeshes.isEmpty() || !dirtyMaterials.isEmpty();
    }

    /**
     * Checks for pending evaluation or a previously updated bone that readers still need to process.
     *
     * @return whether an element is dirty or the last-updated bone mask is nonempty
     */
    public boolean shouldUpdate() {
        return isDirty() || !lastUpdatedBones.isEmpty();
    }

    /**
     * Clears the four accumulated last-updated masks while retaining pending dirty work and reader change histories.
     */
    public void clearLastChanged() {
        lastUpdatedBones.clear();
        lastUpdatedVertices.clear();
        lastUpdatedMeshes.clear();
        lastUpdatedMaterials.clear();
    }

    /**
     * Checks the pending mask for vertices.
     *
     * @return whether any vertices are awaiting update
     */
    public boolean isVerticesDirty()  { return !dirtyVertices.isEmpty(); }
    /**
     * Checks the pending mask for bones.
     *
     * @return whether any bones are awaiting update
     */
    public boolean isBonesDirty()     { return !dirtyBones.isEmpty(); }
    /**
     * Checks the pending mask for meshes.
     *
     * @return whether any meshes are awaiting update
     */
    public boolean isMeshesDirty()    { return !dirtyMeshes.isEmpty(); }
    /**
     * Checks the pending mask for materials.
     *
     * @return whether any materials are awaiting update
     */
    public boolean isMaterialsDirty() { return !dirtyMaterials.isEmpty(); }

    // ── Update ────────────────────────────────────────────────────

    /**
     * Evaluates the dirty vertex, bone and material slots with registered definitions, reusing their result objects; a dirty mesh records its index in the last-updated mask. Publishes the dirty vertex and material indices to their reader histories and clears pending dirty masks. Results for untouched elements survive.
     */
    public void update() {
        if (!isDirty()) return;

        // Plateau results must survive updates to unrelated elements.

        if (isVerticesDirty()) {
            for (int i = dirtyVertices.nextSetBit(0); i >= 0; i = dirtyVertices.nextSetBit(i + 1)) {
                Vertex v = vertices[i];
                Set<MorphType<Vertex, ?, IdType>> set = vertexMorphsByIndex[i];
                if (set == null || set.isEmpty()) continue;
                VertexResult r = vertexResults[i];
                if (r == null) {
                    r = new VertexResult(v);
                    vertexResults[i] = r;
                }
                r.reset();
                morphVertex(v, set, r);
                lastUpdatedVertices.set(i);
            }
        }

        if (isBonesDirty()) {
            for (int i = dirtyBones.nextSetBit(0); i >= 0; i = dirtyBones.nextSetBit(i + 1)) {
                Bone b = bones[i];
                Set<MorphType<Bone, ?, IdType>> set = morph.getBoneMorphs().get(b);
                if (set == null || set.isEmpty()) continue;
                BoneResult r = boneResults.computeIfAbsent(b, BoneResult::new);
                r.reset();
                morphBone(b, set, r);
                lastUpdatedBones.set(i);
            }
        }

        if (isMeshesDirty()) {
            for (int i = dirtyMeshes.nextSetBit(0); i >= 0; i = dirtyMeshes.nextSetBit(i + 1))
                lastUpdatedMeshes.set(i);
        }

        if (isMaterialsDirty()) {
            for (int i = dirtyMaterials.nextSetBit(0); i >= 0; i = dirtyMaterials.nextSetBit(i + 1)) {
                Material m = materials[i];
                Set<MorphType<Material, ?, IdType>> set = morph.getMaterialMorphs().get(m);
                if (set == null || set.isEmpty()) continue;
                MaterialResult r = materialResults.computeIfAbsent(m, MaterialResult::new);
                r.reset();
                morphMaterial(m, set, r);
                lastUpdatedMaterials.set(i);
            }
        }

        vertexChanges.mark(dirtyVertices);
        materialChanges.mark(dirtyMaterials);
        clearAllDirtyMarks();
    }

    // ── Element morphing → populates Result objects ───────────────

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void morphVertex(Vertex v, Set<MorphType<Vertex, ?, IdType>> set, VertexResult r) {
        for (MorphType<Vertex, ?, IdType> mt : set) {
            float value = factorValue(mt);
            if (value <= 0f) continue;
            float factor = factorFactor(mt);

            if (mt.getClass() == VertexPosMorph.class) {
                VertexPosMorph<?> position = (VertexPosMorph<?>) mt;
                Vector3f origin = position.getOriginal().getPosition();
                Vector3f target = position.getTargetPosition();
                float weight = value * factor;
                r.addPosition((target.x - origin.x) * weight, (target.y - origin.y) * weight,
                        (target.z - origin.z) * weight);
            } else if (mt instanceof VertexPosMorph) {
                // Keep overridden morph() behavior for third-party subclasses.
                r.addPosition((Vector3f) mt.morph(v, value, factor));
            } else if (mt instanceof VertexNormalMorph<?> vnm) {
                r.addNormal(vnm.getMesh(), (Vector3f) mt.morph(v, value, factor));
            } else if (mt instanceof VertexUvMorph<?> uvm) {
                r.addUv(uvm.getMesh(), uvm.getMaterial(), (Vector2f) mt.morph(v, value, factor));
            } else if (mt instanceof VertexTangentMorph) {
                r.addTangent((Vector4f) mt.morph(v, value, factor));
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void morphBone(Bone b, Set<MorphType<Bone, ?, IdType>> set, BoneResult r) {
        for (MorphType<Bone, ?, IdType> mt : set) {
            float value = factorValue(mt);
            if (value <= 0f) continue;
            float factor = factorFactor(mt);
            if (mt instanceof BoneTransformMorph) {
                r.setTransform((Transform) mt.morph(b, value, factor));
            }
        }
        transformCache.put(b, r.getTransform());
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void morphMaterial(Material m, Set<MorphType<Material, ?, IdType>> set, MaterialResult r) {
        for (MorphType<Material, ?, IdType> mt : set) {
            float value = factorValue(mt);
            if (value <= 0f) continue;
            float factor = factorFactor(mt);

            if (mt instanceof MaterialColorMorph<?> colorMorph) {
                r.addColor((Vector4f) mt.morph(m, value, factor), colorMorph.getBlendMode());
            } else if (mt instanceof MaterialSpecularMorph) {
                r.addSpecular((Vector4f) mt.morph(m, value, factor), BlendMode.ADD);
            } else if (mt instanceof MaterialAmbientMorph) {
                r.addAmbient((Vector4f) mt.morph(m, value, factor), BlendMode.ADD);
            } else if (mt instanceof MaterialEdgeColorMorph) {
                r.addEdgeColor((Vector4f) mt.morph(m, value, factor), BlendMode.ADD);
            } else if (mt instanceof SpriteFrameMorph<?> sm) {
                r.setSpriteFrame(sm.getSpriteSetIndex(), (Integer) mt.morph(m, value, factor));
            } else if (mt instanceof MaterialFrameMorph) {
                r.setMaterialFrame((Integer) mt.morph(m, value, factor));
            }
        }
    }

    // ── Cleanup ───────────────────────────────────────────────────

    /**
     * Drops pending dirtiness for all four element kinds. Last-updated indices, activation inputs, computed results and reader histories are retained.
     */
    public void clearAllDirtyMarks() {
        dirtyVertices.clear(); dirtyBones.clear();
        dirtyMeshes.clear(); dirtyMaterials.clear();
    }

    /**
     * Resets allocated result objects in place, clears the bone transform cache, publishes a full vertex and material refresh, and marks all bones last-updated. Activation inputs and pending dirty marks are retained.
     */
    public void clearResults() {
        for (VertexResult r : vertexResults) if (r != null) r.reset();
        boneResults.values().forEach(BoneResult::reset);
        meshResults.values().forEach(MeshResult::reset);
        materialResults.values().forEach(MaterialResult::reset);
        transformCache.clear();
        BitSet all = new BitSet();
        all.set(0, vertices.length);
        vertexChanges.mark(all);
        all.clear();
        all.set(0, materials.length);
        materialChanges.mark(all);
        lastUpdatedBones.set(0, bones.length);
    }

    /**
     * Clears the accumulated last-updated vertex, bone, mesh and material masks; other readers’ versioned histories are retained.
     */
    public void resetLastUpdated() {
        lastUpdatedVertices.clear(); lastUpdatedBones.clear();
        lastUpdatedMeshes.clear(); lastUpdatedMaterials.clear();
    }

    // ── Blend-on-read output ports ────────────────────────────────

    /** Result for a model vertex, or null. Array-backed (no hashing) on the per-frame render path. */
    @Nullable
    private VertexResult resultAt(Vertex vertex) {
        int idx = vertex.getIndex();
        return idx >= 0 && idx < vertexResults.length ? vertexResults[idx] : null;
    }

    /**
     * Writes the vertex’s original position plus its current morph displacement.
     *
     * @param vertex model vertex to sample
     * @param dest vector to overwrite
     * @return the supplied destination
     */
    public Vector3f getVertexPos(Vertex vertex, Vector3f dest) {
        VertexResult r = resultAt(vertex);
        return (r != null && r.getPosition() != null)
                ? dest.set(vertex.getPosition()).add(r.getPosition())
                : dest.set(vertex.getPosition());
    }

    /**
     * Copies the mesh-specific original normal when there is no delta. With a delta, writes the sum and normalizes it if its squared length is positive.
     *
     * @param vertex model vertex to sample
     * @param mesh mesh identifying the source normal
     * @param dest vector to overwrite
     * @return the supplied destination
     */
    public Vector3f getVertexNormal(Vertex vertex, Mesh mesh, Vector3f dest) {
        VertexResult r = resultAt(vertex);
        if (r != null) {
            Vector3f delta = r.getNormals().get(mesh);
            if (delta != null) {
                dest.set(vertex.getNormal(mesh)).add(delta);
                if (dest.lengthSquared() > 0f) dest.normalize();
                return dest;
            }
        }
        return dest.set(vertex.getNormal(mesh));
    }

    /**
     * Writes the mesh- and material-specific source UV plus its current delta, treating a missing source UV as zero.
     *
     * @param vertex model vertex to sample
     * @param mesh mesh identifying the UV channel
     * @param material material identifying the UV channel
     * @param dest vector to overwrite
     * @return the supplied destination
     */
    public Vector2f getVertexUv(Vertex vertex, Mesh mesh, Material material, Vector2f dest) {
        VertexResult r = resultAt(vertex);
        if (r != null) {
            Map<Material, Vector2f> matMap = r.getUvs().get(mesh);
            if (matMap != null) {
                Vector2f delta = matMap.get(material);
                if (delta != null) {
                    Vector2f uv = vertex.getUV(mesh, material);
                    return dest.set(uv != null ? uv : new Vector2f()).add(delta);
                }
            }
        }
        Vector2f uv = vertex.getUV(mesh, material);
        return dest.set(uv != null ? uv : new Vector2f());
    }

    /**
     * Copies the computed tangent delta when present; otherwise the destination retains its current value.
     *
     * @param vertex model vertex to sample
     * @param dest vector to receive an available tangent delta
     */
    @Nullable
    public void getVertexTangent(Vertex vertex, Vector4f dest) {
        VertexResult r = resultAt(vertex);
        if (r == null || r.getTangent() == null) return;
        dest.set(r.getTangent());
    }

    /**
     * Postmultiplies the current destination by the bone’s original transform, then by its morph transform when present. Start with an identity destination to obtain just the local result.
     *
     * @param bone model bone to sample
     * @param dest existing transform accumulator
     */
    public void getBoneTransform(Bone bone, Transform dest) {
        BoneResult r = boneResults.get(bone);
        dest.mul(bone.getTransform());
        if (r == null || r.getTransform() == null) return;
        dest.mul(r.getTransform());
    }

    /**
     * Copies the sprite’s source color, applies any component-wise multiplier and then adds the accumulated color offset.
     *
     * @param material material identifying the color result
     * @param sprite source of the original color
     * @param dest vector to overwrite
     */
    public void getMaterialColor(Material material, Sprite sprite, Vector4f dest) {
        MaterialResult r = materialResults.get(material);
        if (r != null && (r.getColorMultiply() != null || r.getColorAdd() != null)) {
            dest.set(sprite.color);
            if (r.getColorMultiply() != null) dest.mul(r.getColorMultiply());
            if (r.getColorAdd() != null) dest.add(r.getColorAdd());
            return;
        }
        dest.set(sprite.color);
    }

    /**
     * Copies the sprite’s specular value and combines any material delta using its stored additive or multiplicative blend mode.
     *
     * @param m material identifying the specular result
     * @param sprite source of the original specular value
     * @param dest vector to overwrite
     */
    public void getMaterialSpecular(Material m, Sprite sprite, Vector4f dest) {
        MaterialResult r = materialResults.get(m);
        if (r != null && r.getSpecular() != null) {
            if (r.getSpecularBlendMode() == BlendMode.MULTIPLY) {
                dest.set(sprite.specular).mul(r.getSpecular());
            } else {
                dest.set(sprite.specular).add(r.getSpecular());
            }
            return;
        }
        dest.set(sprite.specular);
    }

    /**
     * Copies the sprite’s ambient value and combines any material delta using its stored additive or multiplicative blend mode.
     *
     * @param m material identifying the ambient result
     * @param sprite source of the original ambient value
     * @param dest vector to overwrite
     */
    public void getMaterialAmbient(Material m, Sprite sprite, Vector4f dest) {
        MaterialResult r = materialResults.get(m);

        if (r != null && r.getAmbient() != null) {
            if (r.getAmbientBlendMode() == BlendMode.MULTIPLY) {
                dest.set(sprite.ambient).mul(r.getAmbient());
            } else {
                dest.set(sprite.ambient).add(r.getAmbient());
            }
            return;
        }
        dest.set(sprite.ambient);
    }

    /**
     * Retains the supplied four UV corners unchanged. For evaluated vertex UVs, use {@link #getVertexUv(Vertex, Mesh, Material, Vector2f)}.
     *
     * @param m material associated with the corners
     * @param uv0 first caller-supplied corner
     * @param uv1 second caller-supplied corner
     * @param uv2 third caller-supplied corner
     * @param uv3 fourth caller-supplied corner
     */
    public void getMaterialUv(Material m, Vector2f uv0, Vector2f uv1, Vector2f uv2, Vector2f uv3) {

    }

//    /** Material edge color: ADD → default + delta, MULTIPLY → default × delta. Falls back to default. */
//    public Vector4f getMaterialEdgeColor(Material m, Sprite sprite, Vector4f dest) {
//        MaterialResult r = materialResults.get(m);
//        if (r != null && r.getEdgeColor() != null) {
//            if (r.getEdgeColorBlendMode() == BlendMode.MULTIPLY)
//                return dest.set().mul(r.getEdgeColor());
//            else
//                return dest.set(defaultEdgeColor).add(r.getEdgeColor());
//        }
//        return dest.set(defaultEdgeColor);
//    }
//
    /**
     * Reads the evaluated sprite-frame selection or the registry’s default for that material.
     *
     * @param m model material to sample
     * @return evaluated sprite frame, zero when a sprite-frame definition exists but has no result, or {@code -1} otherwise
     */
    @NotNull
    public Integer getMaterialSpriteFrame(Material m) {
        MaterialResult r = materialResults.get(m);
        if (r != null && r.getSpriteFrame() != null) return r.getSpriteFrame();
        Set<MorphType<Material, ?, IdType>> definitions = morph.getMaterialMorphs().get(m);
        return definitions != null && definitions.stream().anyMatch(mt -> mt instanceof SpriteFrameMorph) ? 0 : -1;
    }

    /**
     * Reads the evaluated material frame, which indexes the material’s sprite-set list.
     *
     * @param m model material to sample
     * @return evaluated frame, zero when a material-frame definition exists but has no result, or {@code -1} otherwise
     */
    @NotNull
    public Integer getMaterialFrameIndex(Material m) {
        MaterialResult r = materialResults.get(m);
        if (r != null && r.getMaterialFrame() != null) return r.getMaterialFrame();
        Set<MorphType<Material, ?, IdType>> definitions = morph.getMaterialMorphs().get(m);
        return definitions != null && definitions.stream().anyMatch(mt -> mt instanceof MaterialFrameMorph) ? 0 : -1;
    }

    /**
     * Resolves the selected material frame to a sprite set, then selects the sprite within that set. The sprite-set lookup handles invalid sprite slots by selecting its first sprite.
     *
     * @param material model material containing the selectable sprite sets
     * @return selected sprite, or {@code null} when the material frame is {@code -1} or the selected sprite slot contains {@code null}
     * @throws IndexOutOfBoundsException if a selected material frame other than {@code -1} falls outside the material’s sprite-set list
     */
    public Sprite getSprite(Material material) {
        int idx = getMaterialFrameIndex(material);
        if (idx == -1) return null;
        return material.getSprites().get(idx)
                .getSprite(getMaterialSpriteFrame(material));
    }

    // ── Blender stub ──────────────────────────────────────────────

    /**
     * Returns the current generic blender lookup result. The implementation returns {@code null}; the typed geometry and material methods read the evaluated results directly.
     *
     * @param <T> target element type
     * @param original source element
     * @param set definitions associated with the element
     * @param results candidate morph results
     * @return {@code null} from this implementation
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    @Nullable
    public <T> BlenderType<T> getBlender(T original, Set<? extends MorphType<T, ?, IdType>> set,
                                         List<IMorphResult<T>> results) { return null; }
}

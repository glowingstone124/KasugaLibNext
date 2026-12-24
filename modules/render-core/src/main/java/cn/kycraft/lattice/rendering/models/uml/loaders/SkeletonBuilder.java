package cn.kycraft.lattice.rendering.models.uml.loaders;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.Vertex;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.BoneBindingData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Anchor;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Skeleton;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.AnchorData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.SkeletonData;
import lombok.NonNull;
import org.jetbrains.annotations.Nullable;

import java.util.*;
import java.util.function.BiFunction;

/**
 * Collects named bones, anchors and vertex bindings for a skeleton build. A build creates
 * new bones and anchors, but writes the computed bindings into the supplied vertex objects.
 * The collected inputs are retained until replaced or cleared; they can be built again.
 */
public class SkeletonBuilder {

    public record BoneRecord(@NonNull String name, @NonNull Transform transform, @Nullable String parentName,
                             @Nullable BoneData boneData, boolean visible) {
        public BoneRecord(String name, Transform transform, @Nullable String parentName, @Nullable BoneData boneData) {
            this(name, transform, parentName, boneData, true);
        }

        private Bone createBone() {
            Bone bone = new Bone(name, transform, boneData);
            bone.setVisible(visible);
            return bone;
        }
    }

    public record AnchorRecord(@NonNull String name, @NonNull Transform transform, @NonNull Collection<String> parentBoneNames, @Nullable AnchorData anchorData) {}

    public record VertexRecord(@NonNull Vertex vertex, @NonNull Collection<String> parentBoneNames) {}

    private final HashMap<String, BoneRecord> boneRecords;

    private final HashMap<String, AnchorRecord> anchorRecords;

    private final HashSet<VertexRecord> vertexRecords;

    private java.util.function.Consumer<SkeletonDynamicsBuilder> dynamics;

    /**
     * Sets the callback run on a fresh dynamics builder after each skeleton is constructed.
     * Replaces any earlier callback and attaches its configuration to that new skeleton.
     *
     * @param configure callback that configures the built skeleton's dynamics
     * @return this builder
     */
    public SkeletonBuilder dynamics(java.util.function.Consumer<SkeletonDynamicsBuilder> configure) {
        dynamics = java.util.Objects.requireNonNull(configure, "configure");
        return this;
    }

    /**
     * Creates an empty builder with no bones, bindings or dynamics callback.
     */
    public SkeletonBuilder() {
        boneRecords = new HashMap<>();
        anchorRecords = new HashMap<>();
        vertexRecords = new HashSet<>();
    }

    /**
     * Registers a visible bone, replacing any previous bone record under the same name.
     *
     * @param name bone key used when resolving parents and bindings
     * @param transform authored bone-local bind transform, retained by reference
     * @param parentName parent bone key, or {@code null} for a root candidate
     * @param boneData optional format-specific bone data
     */
    public void addBone(@NonNull String name, @NonNull Transform transform, @Nullable String parentName, @Nullable BoneData boneData) {
        addBone(name, transform, parentName, boneData, true);
    }

    /**
     * Registers a bone with explicit authored visibility, replacing the record for its name.
     * Parent names are resolved when building, so parents need not be registered first.
     *
     * @param name bone key used when resolving parents and bindings
     * @param transform authored bone-local bind transform, retained by reference
     * @param parentName parent bone key, or {@code null} for a root candidate
     * @param boneData optional format-specific bone data
     * @param visible whether the created bone itself starts visible
     */
    public void addBone(@NonNull String name, @NonNull Transform transform, @Nullable String parentName,
                        @Nullable BoneData boneData, boolean visible) {
        boneRecords.put(name, new BoneRecord(name, transform, parentName, boneData, visible));
    }

    /**
     * Registers an anchor, replacing any previous anchor under the same name. The binding
     * callback sees only parent names that resolve in the built hierarchy, in collection order.
     *
     * @param name anchor's lookup name
     * @param transform authored anchor transform retained by reference
     * @param parentBoneNames collection of bone names retained for build-time resolution
     * @param anchorData optional format-specific anchor data
     */
    public void addAnchor(@NonNull String name, @NonNull Transform transform, @NonNull Collection<String> parentBoneNames, @Nullable AnchorData anchorData) {
        anchorRecords.put(name, new AnchorRecord(name, transform, parentBoneNames, anchorData));
    }

    /**
     * Adds the vertex and its bone names as a binding request. Equal requests share a
     * set entry. Building updates the supplied vertex rather than cloning it.
     *
     * @param vertex vertex whose binding will be replaced
     * @param parentBoneNames collection of bone names retained for build-time resolution
     */
    public void addVertex(@NonNull Vertex vertex, @NonNull Collection<String> parentBoneNames) {
        vertexRecords.add(new VertexRecord(vertex, parentBoneNames));
    }

    /**
     * Discards all collected bone, anchor and vertex records and the dynamics callback.
     * This does not undo assignments made by a previous build.
     */
    public void clear() {
        boneRecords.clear();
        anchorRecords.clear();
        vertexRecords.clear();
        dynamics = null;
    }

    /**
     * Creates a skeleton from one parentless bone and its reachable descendants. If multiple
     * roots are registered, their selection and the resulting bone array order are unspecified.
     * Missing names in anchor and vertex binding requests are omitted; callbacks receive the
     * remaining bones in the order supplied. Building leaves the registrations intact.
     *
     * @param skeletonData optional shared data retained by the new skeleton
     * @param rootTransform parent transform of the root, or {@code null} to use identity
     * @param anchorBindingFunction creates the binding for each registered anchor
     * @param vertexBindingFunction creates the binding assigned to each registered vertex
     * @return the newly built skeleton, with any configured dynamics attached
     * @throws IllegalStateException if no parentless bone was registered
     */
    public Skeleton build(SkeletonData skeletonData, @Nullable Transform rootTransform,
                                      @NonNull BiFunction<AnchorRecord, List<Bone>, BoneBinding> anchorBindingFunction,
                                      @NonNull BiFunction<VertexRecord, List<Bone>, BoneBinding> vertexBindingFunction) {
        BoneRecord rootRecord = null;
        for (BoneRecord record : boneRecords.values()) {
            if (record.parentName == null) {
                rootRecord = record;
                break;
            }
        }
        if (rootRecord == null) {
            throw new IllegalStateException("No root bone found");
        }
        Bone rootBone = rootRecord.createBone();
        Queue<Bone> queue = new LinkedList<>();
        queue.add(rootBone);
        HashMap<String, Bone> boneMap = new HashMap<>();
        HashMap<String, List<Bone>> childrenMap = new HashMap<>();
        boneMap.put(rootBone.getName(), rootBone);
        while (!queue.isEmpty()) {
            Bone bone = queue.poll();
            for (BoneRecord record : boneRecords.values()) {
                if (bone.getName().equals(record.parentName)) {
                    Bone childBone = record.createBone();
                    childrenMap.computeIfAbsent(bone.getName(), k -> new ArrayList<>()).add(childBone);
                    boneMap.put(childBone.getName(), childBone);
                    childBone.setParent(bone);
                    queue.add(childBone);
                }
            }
        }
        for (Bone bone : boneMap.values()) {
            bone.setChildren(childrenMap.getOrDefault(bone.getName(), new ArrayList<>()).toArray(new Bone[0]));
        }
        HashMap<String, Anchor> anchorMap = new HashMap<>();
        for (AnchorRecord record : anchorRecords.values()) {
            List<Bone> parentBones = new ArrayList<>();
            for (String pBN : record.parentBoneNames) {
                Bone parentBone = boneMap.get(pBN);
                if (parentBone != null) {
                    parentBones.add(parentBone);
                }
            }
            Anchor anchor = new Anchor(record.name, anchorBindingFunction.apply(record, parentBones), record.transform, record.anchorData);
            anchorMap.put(anchor.getName(), anchor);
        }
        for (VertexRecord record : vertexRecords) {
            List<Bone> parentBones = new ArrayList<>();
            for (String pBN : record.parentBoneNames) {
                Bone parentBone = boneMap.get(pBN);
                if (parentBone != null) {
                    parentBones.add(parentBone);
                }
            }
            record.vertex.setBinding((BoneBinding) vertexBindingFunction.apply(record, parentBones));
        }
        @SuppressWarnings("unchecked")
        Skeleton skeleton = new Skeleton(
                boneMap.values().toArray(new Bone[0]),
                rootBone,
                anchorMap.values().toArray(new Anchor[0]),
                skeletonData,
                rootTransform == null ? new Transform() : rootTransform
        );
        if (dynamics != null) {
            SkeletonDynamicsBuilder builder = new SkeletonDynamicsBuilder(skeleton);
            dynamics.accept(builder);
            builder.attach();
        }
        return skeleton;
    }
}

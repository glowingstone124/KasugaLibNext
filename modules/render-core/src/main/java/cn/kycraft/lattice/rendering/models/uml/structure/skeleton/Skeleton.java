package cn.kycraft.lattice.rendering.models.uml.structure.skeleton;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.BoundIkRig;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkRigMerger;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.AnchorData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.SkeletonData;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.data.BoneBindingData;
import cn.kycraft.lattice.structure.Pair;
import cn.kycraft.lattice.rendering.models.uml.structure.basic.BoneBinding;
import cn.kycraft.lattice.rendering.models.uml.math.binding.BoneBindingFunc;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.Queue;
import java.util.Arrays;
import java.util.Objects;

/**
 * Shared model definition for an authored bone hierarchy, named anchors and cached bind
 * transforms. Bone indices follow the supplied bone array; absolute transforms are
 * captured by walking the root and its children. Per-instance animation and physics
 * state belongs to a {@link cn.kycraft.lattice.rendering.models.uml.dynamic.SkeletonInstance} instead.
 */
@Getter
public class Skeleton {

    private final Bone[] bones;

    private final Bone root;

    private final SkeletonData data;

    /** Shared authored rig. Configure before creating model instances. */
    @NonNull
    @Setter
    private SkeletonDynamics dynamics = SkeletonDynamics.EMPTY;

    /** Immutable IK binding installed during model construction, before any instances are created. */
    private BoundIkRig ikRig;

    /** Replaces the mounted IK binding; null clears it. */
    public void setIkRig(BoundIkRig rig) {
        requireOwnRig(rig);
        this.ikRig = rig;
    }

    /** Merges another IK binding into the mounted rig, preserving mount order and rejecting conflicts. */
    public void addIkRig(BoundIkRig rig) {
        if (rig == null) return;
        requireOwnRig(rig);
        this.ikRig = IkRigMerger.merge(this, this.ikRig, rig);
    }

    private void requireOwnRig(BoundIkRig rig) {
        if (rig != null && rig.skeleton() != this)
            throw new IllegalArgumentException("IK rig belongs to another skeleton");
    }

    private Anchor[] anchors;

    private final HashMap<String, Bone> boneMap;
    private final HashMap<String, Anchor> anchorMap;
    private final HashMap<Bone, Pair<Transform, Transform>> boneTransforms;

    @NonNull
    @Setter
    private Transform transform;

    /**
     * Builds the name indexes and captures bind transforms along the authored hierarchy.
     * Assemble the hierarchy and its bind pose before constructing the skeleton.
     *
     * @param bones bone array retained by the skeleton; indices are assigned in array order
     * @param root root bone of the authored hierarchy
     * @param anchors initial anchor array, retained until an anchor is appended
     * @param data optional model-specific skeleton data, retained by reference
     * @param transform parent transform of the root in bind space, retained by reference
     */
    public Skeleton(Bone[] bones, Bone root,
                    Anchor[] anchors,
                    SkeletonData data, @NonNull Transform transform) {
        this.bones = bones;
        this.root = root;
        this.data = data;
        this.transform = transform;
        this.anchors = anchors;
        this.boneMap = new HashMap<>();
        this.anchorMap = new HashMap<>();
        this.boneTransforms = new HashMap<>();
        int i = 0;
        for (Bone bone : bones) {
            bone.setIndex(i);
            i++;
            if (bone.getName().isEmpty()) continue;
            boneMap.put(bone.getName(), bone);
        }
        for (Anchor anchor : anchors) {
            anchorMap.put(anchor.getName(), anchor);
        }
        getInverse();
    }

    /**
     * Looks up an anchor by its exact authored name.
     *
     * @param name anchor name
     * @return the stored anchor object, or {@code null} if the name has no match
     */
    public Anchor getAnchor(String name) {
        return anchorMap.get(name);
    }

    /** Author a rigid attachment in bone-local space, before creating instances or cached assemblies. */
    public Anchor defineAnchor(String name, Bone bone, Transform localOffset) {
        Objects.requireNonNull(name); Objects.requireNonNull(bone); Objects.requireNonNull(localOffset);
        if (name.isBlank() || anchorMap.containsKey(name)) throw new IllegalArgumentException("Anchor name must be nonblank and unique: " + name);
        if (!boneTransforms.containsKey(bone)) throw new IllegalArgumentException("Anchor bone does not belong to this skeleton");
        @SuppressWarnings("unchecked")
        BoneBinding binding = new BoneBinding(new Pair[]{Pair.of(bone, 1f)}, BoneBindingFunc.BDEF, null);
        Anchor anchor = new Anchor(name, binding, getBindingAbsolute(bone).copy().mul(localOffset), null);
        anchors = Arrays.copyOf(anchors, anchors.length + 1);
        anchors[anchors.length - 1] = anchor;
        anchorMap.put(name, anchor);
        return anchor;
    }

    /**
     * Initializes the absolute and inverse bind-transform cache when it is empty. Construction
     * already performs this step. Later calls reuse the cached bind pose; to use another bind
     * hierarchy or root-parent transform, construct a skeleton with those authored inputs.
     */
    public void getInverse() {
        if (!boneTransforms.isEmpty()) return;
        Queue<Pair<Bone, Transform>> queue = new LinkedList<>();
        // Fix (Bug #2): 根骨骼的绑定变换应包含其自身局部变换。
        // 原代码: queue.add(Pair.of(root, getTransform()));
        // 问题: 仅使用 skeleton.transform 作为根骨骼的父变换，忽略了 root.getTransform()，
        //       导致根骨骼的位移/旋转在整个骨骼层级中被丢失。
        // 修复: 根骨骼的绑定绝对变换 = skeleton.transform * root.getTransform()。
        Transform rootWorldTransform = getTransform().copy().mul(root.getTransform());
        queue.add(Pair.of(root, rootWorldTransform));
        recursiveUpdate(queue);
    }

    private void recursiveUpdate(Queue<Pair<Bone, Transform>> queue) {
        while (!queue.isEmpty()) {
            Pair<Bone, Transform> pair = queue.poll();
            Bone bone = pair.getFirst();
            Transform parentTransform = pair.getSecond();
            if (bone == root) {
                boneTransforms.put(bone, Pair.of(parentTransform.copy(), parentTransform.copy().invert()));
            }
            if (bone.getChildren() == null) continue;
            for (Bone child : bone.getChildren()) {
                if (child == null) continue;
                Transform transform = parentTransform.copy().mul(child.getTransform());
                boneTransforms.put(child, Pair.of(transform, transform.invert()));
                queue.add(Pair.of(child, transform));
            }
        }
    }

    /**
     * Looks up the cached transform from the bone's local coordinates to the skeleton's bind
     * space, including the authored root-parent transform.
     *
     * @param bone a bone in this skeleton's bind hierarchy
     * @return the shared cached transform; call {@link Transform#copy()} for an editable copy
     * @throws IllegalArgumentException if the bone has no cached bind transform in this skeleton
     */
    public Transform getBindingAbsolute(Bone bone) {
        if (!boneTransforms.containsKey(bone)) {
            throw new IllegalArgumentException("Bone not found in skeleton: " + bone.getName());
        }
        return boneTransforms.get(bone).getFirst();
    }

    /**
     * Looks up the cached inverse bind transform, from skeleton bind space to the bone's
     * local coordinates.
     *
     * @param bone a bone in this skeleton's bind hierarchy
     * @return the shared cached transform; call {@link Transform#copy()} for an editable copy
     * @throws IllegalArgumentException if the bone has no cached bind transform in this skeleton
     */
    public Transform getBindingInverse(Bone bone) {
        if (!boneTransforms.containsKey(bone)) {
            throw new IllegalArgumentException("Bone not found in skeleton: " + bone.getName());
        }
        return boneTransforms.get(bone).getSecond();
    }
}

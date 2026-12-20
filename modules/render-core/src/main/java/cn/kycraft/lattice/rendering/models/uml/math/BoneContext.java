package cn.kycraft.lattice.rendering.models.uml.math;

import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.Bone;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;

/**
 * One bone influence passed to a vertex skinning function. A context collected
 * from a skeleton instance keeps references to its transforms; treat them as
 * read-only during the callback and copy them if a pose snapshot is needed.
 *
 * @param <T> bone metadata type
 * @param bone the bone referenced by the vertex binding
 * @param weight the influence weight supplied by the vertex binding
 * @param data the bone's metadata
 * @param transform the authored local pose adjustment, or identity if unset
 * @param bindTransform the bone's absolute transform in the bind pose
 * @param absTransform the bone's evaluated absolute pose transform
 * @param invTransform the inverse absolute bind transform, mapping a bind-pose
 *                     model point into bone-local coordinates
 */
public record BoneContext<T extends BoneData>(Bone bone, float weight, T data,
                                              Transform transform,
                                              Transform bindTransform,
                                              Transform absTransform,
                                              Transform invTransform) {
}

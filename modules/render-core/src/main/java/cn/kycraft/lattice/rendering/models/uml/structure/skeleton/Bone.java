package cn.kycraft.lattice.rendering.models.uml.structure.skeleton;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import lombok.Getter;
import lombok.NonNull;
import lombok.Setter;
import org.jetbrains.annotations.Nullable;

/**
 * An authored skeleton joint with a local bind transform, optional data and hierarchy
 * links. Authored visibility is a property of this shared bone, not an instance pose.
 */
@Getter
public class Bone {

    private final String name;

    @NonNull
    @Setter
    private Transform transform;

    @Nullable
    private final BoneData boneData;

    @Nullable
    @Setter
    private Bone parent;

    @Nullable
    @Setter
    private Bone[] children;

    @Getter
    @Setter
    private int index;

    /** Authored visibility, configured before creating the model. */
    @Setter
    private boolean visible = true;

    /**
     * Creates an initially visible bone with no parent or children assigned. The supplied
     * transform and optional payload are stored by reference.
     *
     * @param name authored bone name
     * @param transform bone-local bind transform
     * @param boneData optional format-specific data
     */
    public Bone(String name, @NonNull Transform transform, @Nullable BoneData boneData) {
        this.name = name;
        this.boneData = boneData;
        this.transform = transform;
    }

    /**
     * Walks this bone and its parents until the root or the first hidden bone.
     *
     * @return true if this bone and every ancestor are authored as visible
     */
    public boolean isVisibleInHierarchy() {
        for (Bone bone = this; bone != null; bone = bone.getParent()) {
            if (!bone.isVisible()) return false;
        }
        return true;
    }
}

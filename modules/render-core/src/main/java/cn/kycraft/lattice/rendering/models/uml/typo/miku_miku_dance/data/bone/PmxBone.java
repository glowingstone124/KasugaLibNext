package cn.kycraft.lattice.rendering.models.uml.typo.miku_miku_dance.data.bone;

import cn.kycraft.lattice.rendering.models.uml.structure.skeleton.data.BoneData;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

/**
 * Describes one PMX skeleton entry in file-index order. Positions read from PMX are absolute
 * bind positions in model space. Conversion can rescale the stored vectors in place before
 * runtime bones are created; copy a vector first if its original file-space value is needed.
 */
public class PmxBone implements BoneData {

    /**
     * Bone name decoded from the model's local-language field.
     */
    public final String localBoneName;

    /**
     * Bone name decoded from the separate English-language field.
     */
    public final String engBoneName;

    /**
     * Absolute bind position, in PMX model units when read. The constructor retains this
     * vector; computing a parent-relative bind translation is a separate step.
     */
    public final Vector3f position;

    /**
     * Signed zero-based index into the file's bone table, with {@code -1} denoting a root.
     */
    public final Number parentBoneIndex;

    /**
     * Deformation layer number stored in the PMX bone entry.
     */
    public final int transformPriority;

    /**
     * Decoded behavior flags that determine which optional parts of the bone entry follow.
     */
    public final PmxBoneFlags flags;

    /**
     * A bone-table index ({@link Number}) when the tail-position flag selects a bone,
     * otherwise a {@link Vector3f} offset from this bone's bind position in model units.
     */
    public final Object tailObject;

    /**
     * Grant source bone index and influence weight when rotation or translation inheritance
     * is enabled; otherwise {@code null} in a decoded entry.
     */
    public final @Nullable ParentBoneInherit inherit;

    /**
     * Fixed rotation-axis direction from the file, or {@code null} when the fixed-axis
     * flag is clear.
     */
    public final @Nullable Vector3f fixedAxis;

    /**
     * Authored local X and Z directions, or {@code null} when local axes are not supplied.
     */
    public final @Nullable LocalAxis localAxis;

    /**
     * Signed 32-bit external-parent key when the external-parent flag is set. The reader
     * stores {@code -1} when the flag is clear. This key is separate from the bone-table
     * index in {@link #parentBoneIndex}.
     */
    public final Number foreignParentBoneIndex;

    /**
     * IK target, iteration settings and link chain when this entry is an IK controller;
     * otherwise {@code null} in a decoded entry.
     */
    public final @Nullable PmxIKBone ik;

    /**
     * Stores the supplied bone fields directly, retaining the mutable vector and optional
     * payload references. When constructing an entry, match its tail and optional payloads
     * to its flags.
     *
     * @param localBoneName local-language name
     * @param engBoneName English-language name
     * @param position absolute bind position in model units
     * @param parentBoneIndex file bone index, or {@code -1} for a root
     * @param transformPriority PMX deformation layer number
     * @param flags decoded behavior and layout flags
     * @param tailObject tail bone index or relative tail-offset vector, according to the flag
     * @param inherit grant source and weight, or {@code null}
     * @param fixedAxis fixed rotation-axis direction, or {@code null}
     * @param localAxis local X and Z directions, or {@code null}
     * @param foreignParentBoneIndex external-parent key, or {@code -1} when absent in the file
     * @param ik IK controller data, or {@code null}
     */
    public PmxBone(String localBoneName,
                   String engBoneName,
                   Vector3f position,
                   Number parentBoneIndex,
                   int transformPriority,
                   PmxBoneFlags flags,
                   Object tailObject,
                   @Nullable ParentBoneInherit inherit,
                   @Nullable Vector3f fixedAxis,
                   @Nullable LocalAxis localAxis,
                   Number foreignParentBoneIndex,
                   @Nullable PmxIKBone ik) {
        this.localBoneName = localBoneName;
        this.engBoneName = engBoneName;
        this.position = position;
        this.parentBoneIndex = parentBoneIndex;
        this.transformPriority = transformPriority;
        this.flags = flags;
        this.tailObject = tailObject;
        this.inherit = inherit;
        this.fixedAxis = fixedAxis;
        this.localAxis = localAxis;
        this.foreignParentBoneIndex = foreignParentBoneIndex;
        this.ik = ik;
    }
}

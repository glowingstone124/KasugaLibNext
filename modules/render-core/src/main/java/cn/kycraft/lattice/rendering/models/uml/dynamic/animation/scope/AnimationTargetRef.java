package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.Objects;

/**
 * Stable logical address of one animation write endpoint.
 *
 * <p>The channel identifies the output contract, and the address picks a destination within that
 * channel in the owning scope. Both components identify the slot. Bone, morph, material and IK
 * outputs belong to one model-pose target; a part-root target addresses a rigid model instance
 * inside a model group.
 *
 * @param channel output channel for this slot
 * @param address non-blank destination name within the channel, stored verbatim
 */
public record AnimationTargetRef(TargetChannel channel, String address) {

    /** Channel for publishing the combined pose of a model. */
    public static final TargetChannel MODEL_POSE = new TargetChannel("lattice:model_pose");
    /** Channel for publishing a camera pose. */
    public static final TargetChannel CAMERA_POSE = new TargetChannel("lattice:camera_pose");
    /** Channel for publishing the root transform of a rigid model part. */
    public static final TargetChannel PART_ROOT = new TargetChannel("lattice:part_root");
    /** Channel for publishing values to named property slots. */
    public static final TargetChannel PROPERTY = new TargetChannel("lattice:property");

    /**
     * Creates an address for the supplied channel and destination.
     *
     * @param channel non-null output channel
     * @param address non-null, non-blank destination name, stored verbatim
     * @throws IllegalArgumentException if the address is blank
     */
    public AnimationTargetRef {
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(address, "address");
        if (address.isBlank()) {
            throw new IllegalArgumentException("target address must not be blank");
        }
    }

    /**
     * Identifies the standard model pose slot.
     *
     * @return the {@code pose} address in the {@link #MODEL_POSE} channel
     */
    public static AnimationTargetRef modelPose() {
        return new AnimationTargetRef(MODEL_POSE, "pose");
    }

    /**
     * Identifies the standard camera pose slot.
     *
     * @return the {@code pose} address in the {@link #CAMERA_POSE} channel
     */
    public static AnimationTargetRef cameraPose() {
        return new AnimationTargetRef(CAMERA_POSE, "pose");
    }

    /**
     * Identifies a rigid part's root slot by address.
     *
     * @param address non-null, non-blank part address, used verbatim
     * @return the supplied address in the {@link #PART_ROOT} channel
     * @throws IllegalArgumentException if the address is blank
     */
    public static AnimationTargetRef partRoot(String address) {
        return new AnimationTargetRef(PART_ROOT, address);
    }

    /**
     * Identifies a rigid part's root slot by zero-based index.
     *
     * @param index non-negative part index
     * @return the {@code part/<index>} address in the {@link #PART_ROOT} channel
     * @throws IllegalArgumentException if the index is negative
     */
    public static AnimationTargetRef partRoot(int index) {
        if (index < 0) {
            throw new IllegalArgumentException("part index must be non-negative");
        }
        return partRoot("part/" + index);
    }

    /**
     * Alias for the indexed part-root address.
     *
     * @param index non-negative part index
     * @return the same address as {@link #partRoot(int)}
     * @throws IllegalArgumentException if the index is negative
     * @deprecated Use {@link #partRoot(int)}.
     */
    @Deprecated(forRemoval = false)
    public static AnimationTargetRef part(int index) {
        return partRoot(index);
    }

    /**
     * Identifies a named property slot in this scope.
     *
     * @param name non-null, non-blank property name, used verbatim as the address
     * @return the supplied name in the {@link #PROPERTY} channel
     * @throws IllegalArgumentException if the name is blank
     */
    public static AnimationTargetRef property(String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("property name must not be blank");
        }
        return new AnimationTargetRef(PROPERTY, name);
    }
}

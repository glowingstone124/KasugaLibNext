package cn.kycraft.lattice.create.content.train.security;

import net.minecraft.resources.ResourceLocation;

/**
 * A change between two distinct insulated-joint levels. A provider establishes its baseline
 * from the first valid level and reports subsequent changes in its acquisition message list.
 *
 * @param sequence producer-supplied ordering token
 * @param previous level before the change
 * @param current level after the change
 */
public record JointTransition(long sequence, boolean previous, boolean current)
        implements TrainSignalMessage {
    /** Namespaced message type for an insulated-joint level transition. */
    public static final ResourceLocation TYPE =
            ResourceLocation.fromNamespaceAndPath("lattice", "insulated_joint_transition");

    /**
     * Creates an indication change from the previous level to the current level.
     *
     * @throws IllegalArgumentException if both levels are identical
     */
    public JointTransition {
        if (previous == current) throw new IllegalArgumentException("Not a transition");
    }

    /**
     * Identifies this message as an insulated-joint transition.
     *
     * @return {@link #TYPE}
     */
    @Override
    public ResourceLocation type() {
        return TYPE;
    }
}

package cn.kycraft.lattice.create.content.train.security;

import net.minecraft.resources.ResourceLocation;

/** Typed acquisition extension point for monitoring systems; not a bag of arbitrary fields. */
public interface TrainSignalMessage {
    /**
     * Identifies the meaning of this provider-supplied acquisition message.
     *
     * @return namespaced message type
     */
    ResourceLocation type();
}

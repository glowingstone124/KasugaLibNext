package cn.kycraft.lattice.create.content.train.graph;

import net.minecraft.nbt.CompoundTag;

/**
 * Extension data attached to a track edge under the registered ID of its payload type.
 */
public interface EdgeExtraPayload {
    /**
     * Encodes the data that the type reader receives when the owning edge is restored. {@link EdgeExtraData} writes the palette-encoded feature ID separately.
     *
     * @return payload-specific NBT compound
     */
    CompoundTag write();

    /**
     * Identifies the registration used by {@link EdgeExtraData#setPayload(EdgeExtraPayload)} to select the storage key.
     *
     * @return registered factory and reader for this payload
     */
    EdgeExtraPayloadType<?> getType();
}

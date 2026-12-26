package cn.kycraft.lattice.content.device;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/**
 * Metadata attached to a global device. Its type determines how it is indexed and
 * whether it is included in the device's saved attribute list. Persistent attributes
 * are reconstructed by their registered type's factory.
 */
public abstract class DeviceAttribute {
    /**
     * Identifies this attribute's behavior and persistence factory.
     *
     * @return the attribute type used by the device index and global saved-data store
     */
    public abstract DeviceAttributeType<?> getType();

    /**
     * Writes this attribute's payload. The global store calls this for persistent
     * attributes and stores the returned compound beside the registered type key.
     * The base implementation ignores the lookup provider and returns its input unchanged.
     *
     * @param compoundTag destination for attribute-specific data
     * @param provider registry lookups available when writing the payload
     * @return the compound to store as this attribute's payload
     */
    public CompoundTag save(CompoundTag compoundTag, HolderLookup.Provider provider) {
        return compoundTag;
    }
}

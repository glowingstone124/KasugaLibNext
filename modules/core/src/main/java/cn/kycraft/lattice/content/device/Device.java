package cn.kycraft.lattice.content.device;

import net.minecraft.nbt.CompoundTag;

/**
 * Base state and persistence hooks for a global device. A new device starts clean.
 * The manager captures a dirty device's payload on its next save pass; marking a
 * device and writing its saved-data record to disk are separate operations.
 */
public class Device {
    private boolean dirty;

    /**
     * Marks this instance's payload for the global device manager's next save pass.
     * Setting the flag does not itself serialize the device.
     */
    public void setDirty() {
        this.dirty = true;
    }

    /**
     * Returns the current dirty flag without changing it.
     *
     * @return whether this device is marked for a payload save
     */
    public boolean isDirty() {
        return dirty;
    }

    /**
     * Clears the dirty flag without writing or undoing any device state.
     */
    public void cleanDirty() {
        this.dirty = false;
    }

    /**
     * Writes device-specific payload into NBT. The base implementation leaves the tag
     * unchanged and returns that same object; the global store uses the returned
     * compound as the payload, separately from the type key and attributes.
     *
     * @param tag destination for the device payload
     * @return the compound containing the payload
     */
    public CompoundTag save(CompoundTag tag) {
        return tag;
    }

    /**
     * Restores device-specific state from its payload. The global store supplies a copy
     * of the saved compound. The base implementation does nothing and leaves the
     * dirty flag unchanged.
     *
     * @param data device payload, without the enclosing global record
     */
    public void load(CompoundTag data) {}

    /**
     * Identifies the factory for this device. A device supplied to the global manager
     * must return the same type instance that created it; its registered key is used
     * to reconstruct a saved device.
     *
     * @return the device's type, or {@code null} in this base implementation
     */
    public DeviceType<?> getType() {
        return null;
    }

    /**
     * Receives the source device on the surviving device during a global merge.
     * The base implementation does nothing. An override that changes the surviving
     * payload should call {@link #setDirty()} to have that change saved.
     *
     * @param fromDevice source whose state may be incorporated into this instance
     */
    public void acceptMerge(Device fromDevice) {}
}

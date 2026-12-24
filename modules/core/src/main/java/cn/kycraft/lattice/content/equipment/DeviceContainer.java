package cn.kycraft.lattice.content.equipment;

import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;

/**
 * Describes the physical layout used to create a stationary device inventory.
 */
public interface DeviceContainer {
    /**
     * Provides the slot layout used for both capacity checks and inventory creation.
     *
     * @return the mount definition for this container
     */
    DeviceContainerReg deviceLayout();

    /**
     * Reads capacity from the current device layout.
     *
     * @return the number of physical mounting slots
     */
    default int deviceSlots() {
        return deviceLayout().capacity();
    }

    /**
     * Creates a separate, initially empty inventory for the current layout.
     *
     * @return a new inventory, independent of earlier calls
     */
    default DeviceInventory inventory() {
        return new DeviceInventory(deviceLayout());
    }

    /**
     * Connects an installed inventory to a host that can mark durable changes or notify clients.
     */
    interface Host {
        /**
         * Returns the inventory owned by this host so operations update the installed devices.
         *
         * @return the host's live inventory
         */
        DeviceInventory devices();

        /**
         * Notifies the host after an inventory mutation so it can persist or publish the new state.
         */
        void devicesChanged();
    }
}

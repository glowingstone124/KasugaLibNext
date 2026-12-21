package cn.kycraft.lattice.content.equipment;

import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;

public interface DeviceContainer {
    DeviceContainerReg deviceLayout();

    default int deviceSlots() {
        return deviceLayout().capacity();
    }

    default DeviceInventory inventory() {
        return new DeviceInventory(deviceLayout());
    }

    interface Host {
        DeviceInventory devices();

        void devicesChanged();
    }
}

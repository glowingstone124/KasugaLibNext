package cn.kycraft.lattice.registration.lattice.equipment;

import cn.kycraft.lattice.content.equipment.DeviceContainer;

import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Objects;
import java.util.function.Function;

/**
 * Physical mounting space. One standalone block carries exactly its own type.
 *
 * @param capacity number of physical slots, from one through 64
 * @param role mount category accepted by the layout
 * @param fixed definition accepted by identity for a standalone unit, or null for a multi-slot layout
 */
public record DeviceContainerReg(int capacity, DeviceReg.Role role, DeviceReg<?> fixed) {
    /**
     * Validates physical capacity and requires a fixed device to occupy a one-slot mount of its role.
     *
     * @param capacity number of physical slots, from one through 64
     * @param role mount category accepted by the layout
     * @param fixed definition accepted by identity for a standalone unit, or null for a multi-slot layout
     * @throws NullPointerException if the role is null
     * @throws IllegalArgumentException if the capacity or fixed-device layout is invalid
     */
    public DeviceContainerReg {
        Objects.requireNonNull(role);
        if (capacity < 1 || capacity > 64) throw new IllegalArgumentException("Invalid capacity");
        if (fixed != null && (capacity != 1 || fixed.role() != role))
            throw new IllegalArgumentException("Invalid standalone mount");
    }

    /**
     * Creates a rack accepting equipment-role devices.
     *
     * @param capacity physical slot capacity
     * @return an unfixed equipment layout
     * @throws IllegalArgumentException if the capacity falls outside one through 64
     */
    public static DeviceContainerReg rack(int capacity) {
        return new DeviceContainerReg(capacity, DeviceReg.Role.EQUIPMENT, null);
    }

    /**
     * Creates a mount accepting instrument-role devices.
     *
     * @param capacity physical slot capacity
     * @return an unfixed instrument layout
     * @throws IllegalArgumentException if the capacity falls outside one through 64
     */
    public static DeviceContainerReg instruments(int capacity) {
        return new DeviceContainerReg(capacity, DeviceReg.Role.INSTRUMENT, null);
    }

    /**
     * Creates a one-slot mount reserved for the given definition instance.
     *
     * @param type device definition accepted by the mount
     * @return a fixed layout with the device's role
     */
    public static DeviceContainerReg standalone(DeviceReg<?> type) {
        return new DeviceContainerReg(1, type.role(), type);
    }

    /**
     * Computes the number of slots consumed by a compatible device.
     *
     * @param type proposed device definition
     * @return one for a matching fixed mount, otherwise the device's mounting height
     * @throws IllegalArgumentException if the role or fixed definition does not match
     */
    public int span(DeviceReg<?> type) {
        if (type.role() != role || fixed != null && type != fixed)
            throw new IllegalArgumentException("设备类型与安装位不匹配");
        return fixed == null ? type.units() : 1;
    }

    /**
     * Schedules a block whose declared layout must match this record. The layout is checked when the deferred factory runs.
     *
     * @param <B> block implementing the device-container interface
     * @param blocks block register
     * @param name block path
     * @param factory creates a host block from this layout
     * @return deferred reference to the registered block
     */
    public <B extends Block & DeviceContainer> DeferredBlock<B> block(
            DeferredRegister.Blocks blocks, String name, Function<DeviceContainerReg, B> factory) {
        return blocks.register(
                name,
                () -> {
                    B block = factory.apply(this);
                    if (!equals(block.deviceLayout()))
                        throw new IllegalArgumentException("Wrong layout for " + name);
                    return block;
                });
    }
}

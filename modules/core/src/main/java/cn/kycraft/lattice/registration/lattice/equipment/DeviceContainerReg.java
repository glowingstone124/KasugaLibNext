package cn.kycraft.lattice.registration.lattice.equipment;

import cn.kycraft.lattice.content.equipment.DeviceContainer;

import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Objects;
import java.util.function.Function;

/** Physical mounting space. One standalone block carries exactly its own type. */
public record DeviceContainerReg(int capacity, DeviceReg.Role role, DeviceReg<?> fixed) {
    public DeviceContainerReg {
        Objects.requireNonNull(role);
        if (capacity < 1 || capacity > 64) throw new IllegalArgumentException("Invalid capacity");
        if (fixed != null && (capacity != 1 || fixed.role() != role))
            throw new IllegalArgumentException("Invalid standalone mount");
    }

    public static DeviceContainerReg rack(int capacity) {
        return new DeviceContainerReg(capacity, DeviceReg.Role.EQUIPMENT, null);
    }

    public static DeviceContainerReg instruments(int capacity) {
        return new DeviceContainerReg(capacity, DeviceReg.Role.INSTRUMENT, null);
    }

    public static DeviceContainerReg standalone(DeviceReg<?> type) {
        return new DeviceContainerReg(1, type.role(), type);
    }

    public int span(DeviceReg<?> type) {
        if (type.role() != role || fixed != null && type != fixed)
            throw new IllegalArgumentException("设备类型与安装位不匹配");
        return fixed == null ? type.units() : 1;
    }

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

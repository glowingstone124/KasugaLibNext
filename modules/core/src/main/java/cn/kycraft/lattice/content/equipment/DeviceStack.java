package cn.kycraft.lattice.content.equipment;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;

import java.util.*;

/** One removable device. Its UUID and durable state travel with the actual item stack. */
public final class DeviceStack {
    private DeviceStack() {}

    /**
     * Reads the device UUID, assigning one in the item's custom data on first access.
     *
     * @param stack physical device item to read or initialize
     * @return its persistent device identity
     */
    public static UUID identity(ItemStack stack) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!tag.hasUUID("DeviceId")) {
            tag.putUUID("DeviceId", UUID.randomUUID());
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        return tag.getUUID("DeviceId");
    }

    /**
     * Replaces the device identity while retaining the stack's other custom data.
     *
     * @param stack item to update
     * @param id new physical device identity
     * @throws NullPointerException if the identity is null
     */
    public static void identity(ItemStack stack, UUID id) {
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putUUID("DeviceId", Objects.requireNonNull(id));
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    /**
     * Reads a detached copy of the device's durable state.
     *
     * @param stack device item to read
     * @return the copied state, or an empty compound when no state is stored
     */
    public static CompoundTag state(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY)
                .copyTag()
                .getCompound("State")
                .copy();
    }

    /**
     * Ensures the item has an identity and stores a copy of its state alongside the rest of its custom data.
     *
     * @param stack device item to update
     * @param state durable device state to copy
     */
    public static void state(ItemStack stack, CompoundTag state) {
        identity(stack);
        var tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.put("State", state.copy());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }
}

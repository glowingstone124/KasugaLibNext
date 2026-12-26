package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/** Provides operations for one live slot in a resolved script inventory. */
public final class ScriptItemSlot implements ReusableScriptHandle {
    private final ScriptInventory inventory;
    private final int index;

    ScriptItemSlot(ScriptInventory inventory, int index) {
        this.inventory = inventory;
        this.index = index;
    }

    /**
     * Returns the owning player UUID for a player inventory slot.
     *
     * @return the player UUID, or {@code null} for another inventory kind
     */
    @Api public @Nullable String player() { return inventory.player(); }
    /**
     * Returns the zero-based slot index.
     *
     * @return the slot index
     */
    @Api public int index() { return index; }
    /**
     * Returns the inventory containing this slot.
     *
     * @return the owning inventory handle
     */
    @Api public ScriptInventory inventory() { return inventory; }

    /**
     * Reports the current item snapshot.
     *
     * @param callback the callback receiving the item snapshot
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void get(ScriptFunction callback) throws ScriptException {
        inventory.game.call(callback, () -> ScriptItem.snapshot(access().handler().getStackInSlot(index)));
    }

    /**
     * Replaces the slot with a new item stack.
     *
     * @param id the item resource location
     * @param count the stack count
     * @param callback the callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void set(String id, int count, ScriptFunction callback) throws ScriptException {
        ResourceLocation item = GameData.id(id);
        ScriptItem.checkCount(count);
        inventory.game.call(callback, () -> {
            ItemStack stack = ScriptItem.stack(ScriptItem.resolve(item), count);
            ScriptInventory.Access access = access();
            requireCapacity(access, stack);
            if (!access.handler().isItemValid(index, stack)) throw new IllegalArgumentException("Item is not valid for this slot");
            replace(access, stack);
            return true;
        });
    }

    /**
     * Clears the slot.
     *
     * @param callback the callback receiving whether the slot was cleared
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void clear(ScriptFunction callback) throws ScriptException {
        inventory.game.call(callback, () -> {
            replace(access(), ItemStack.EMPTY);
            return true;
        });
    }

    /**
     * Changes the count of the item currently in the slot.
     *
     * @param count the new stack count, or zero to clear the slot
     * @param callback the callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void setCount(int count, ScriptFunction callback) throws ScriptException {
        if (count == 0) {
            clear(callback);
            return;
        }
        ScriptItem.checkCount(count);
        inventory.game.call(callback, () -> {
            ScriptInventory.Access access = access();
            ItemStack stack = access.handler().getStackInSlot(index);
            if (stack.isEmpty()) throw new IllegalStateException("Cannot change the count of an empty slot");
            ItemStack updated = stack.copyWithCount(count);
            requireCapacity(access, updated);
            replace(access, updated);
            return true;
        });
    }

    /**
     * Changes the damage value of the item currently in the slot.
     *
     * @param damage the new damage value
     * @param callback the callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void setDamage(int damage, ScriptFunction callback) throws ScriptException {
        if (damage < 0) throw new IllegalArgumentException("Item damage cannot be negative");
        inventory.game.call(callback, () -> {
            ScriptInventory.Access access = access();
            ItemStack stack = access.handler().getStackInSlot(index).copy();
            if (!stack.isDamageableItem()) throw new IllegalStateException("Item does not support durability");
            if (damage > stack.getMaxDamage()) throw new IllegalArgumentException("Item damage exceeds maximum durability");
            stack.setDamageValue(damage);
            replace(access, stack);
            return true;
        });
    }

    /**
     * Reads package-scoped custom item data.
     *
     * @param callback the callback receiving the decoded custom data
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void getData(ScriptFunction callback) throws ScriptException {
        inventory.game.call(callback, () -> {
            ItemStack stack = access().handler().getStackInSlot(index);
            CustomData data = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
            return ScriptWorldData.read(data.copyTag(), inventory.game.packageName);
        });
    }

    /**
     * Replaces package-scoped custom item data.
     *
     * @param data the custom data value
     * @param callback the callback receiving whether the update was applied
     * @throws ScriptException if the data or callback is invalid
     */
    @Api
    public void setData(ScriptValue data, ScriptFunction callback) throws ScriptException {
        String value = GameData.encode(data, ScriptWorldData.MAX_VALUE_LENGTH);
        inventory.game.call(callback, () -> {
            ScriptInventory.Access access = access();
            ItemStack stack = access.handler().getStackInSlot(index).copy();
            if (stack.isEmpty()) throw new IllegalStateException("Cannot set data on an empty slot");
            CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> ScriptWorldData.write(tag, inventory.game.packageName, value));
            replace(access, stack);
            return true;
        });
    }

    /**
     * Lists non-transient native component IDs on the item stack.
     *
     * @param callback the callback receiving component IDs
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void componentIds(ScriptFunction callback) throws ScriptException {
        inventory.game.call(callback, () -> access().handler().getStackInSlot(index).getComponents().keySet().stream()
                .filter(type -> type != DataComponents.CUSTOM_DATA && !type.isTransient())
                .map(BuiltInRegistries.DATA_COMPONENT_TYPE::getKey).sorted().map(ResourceLocation::toString).toList());
    }

    /**
     * Reads one native item component.
     *
     * @param componentId the component resource location
     * @param callback the callback receiving the decoded component value
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void component(String componentId, ScriptFunction callback) throws ScriptException {
        ResourceLocation id = GameData.id(componentId);
        inventory.game.call(callback, () -> ScriptItemComponents.read(access().handler().getStackInSlot(index),
                ScriptItemComponents.resolve(id), inventory.game.runtime.server().registryAccess()));
    }

    /**
     * Sets one native item component.
     *
     * @param componentId the component resource location
     * @param value the component value
     * @param callback the callback receiving whether the update was applied
     * @throws ScriptException if the value or callback is invalid
     */
    @Api
    public void setComponent(String componentId, ScriptValue value, ScriptFunction callback) throws ScriptException {
        ResourceLocation id = GameData.id(componentId);
        JsonElement json = GameData.json(value, ScriptItemComponents.MAX_LENGTH);
        inventory.game.call(callback, () -> {
            ScriptInventory.Access access = access();
            ItemStack stack = access.handler().getStackInSlot(index).copy();
            if (stack.isEmpty()) throw new IllegalStateException("Cannot edit components of an empty slot");
            ScriptItemComponents.set(stack, ScriptItemComponents.resolve(id), json, inventory.game.runtime.server().registryAccess());
            return replaceComponents(access, stack);
        });
    }

    /**
     * Removes one native item component.
     *
     * @param componentId the component resource location
     * @param callback the callback receiving whether the component was removed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void removeComponent(String componentId, ScriptFunction callback) throws ScriptException {
        ResourceLocation id = GameData.id(componentId);
        inventory.game.call(callback, () -> {
            ScriptInventory.Access access = access();
            ItemStack stack = access.handler().getStackInSlot(index).copy();
            DataComponentType<?> type = ScriptItemComponents.resolve(id);
            if (!stack.has(type)) return false;
            stack.remove(type);
            return replaceComponents(access, stack);
        });
    }

    private boolean replaceComponents(ScriptInventory.Access access, ItemStack stack) {
        ItemStack.validateComponents(stack.getComponents()).getOrThrow();
        requireCapacity(access, stack);
        if (!access.handler().isItemValid(index, stack)) throw new IllegalArgumentException("Item is not valid for this slot");
        replace(access, stack);
        return true;
    }

    /**
     * Inserts an item stack through the inventory capability.
     *
     * @param id the item resource location
     * @param count the requested stack count
     * @param simulate whether to leave the inventory unchanged
     * @param callback the callback receiving the inserted count
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void insert(String id, int count, boolean simulate, ScriptFunction callback) throws ScriptException {
        ResourceLocation item = GameData.id(id);
        ScriptItem.checkCount(count);
        inventory.game.call(callback, () -> {
            ItemStack stack = ScriptItem.stack(ScriptItem.resolve(item), count);
            ItemStack remainder = access().handler().insertItem(index, stack, simulate);
            return count - remainder.getCount();
        });
    }

    /**
     * Extracts items through the inventory capability.
     *
     * @param count the requested item count
     * @param simulate whether to leave the inventory unchanged
     * @param callback the callback receiving the extracted item snapshot
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void extract(int count, boolean simulate, ScriptFunction callback) throws ScriptException {
        ScriptItem.checkCount(count);
        inventory.game.call(callback, () -> ScriptItem.snapshot(access().handler().extractItem(index, count, simulate)));
    }

    /**
     * Transfers items to another slot in the same script session.
     *
     * @param target the destination slot
     * @param count the requested item count
     * @param callback the callback receiving the transferred count
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void transferTo(ScriptItemSlot target, int count, ScriptFunction callback) throws ScriptException {
        if (target.inventory.game != inventory.game) throw new IllegalArgumentException("Target belongs to another script session");
        ScriptItem.checkCount(count);
        inventory.game.call(callback, () -> transfer(target, count));
    }

    private int transfer(ScriptItemSlot target, int count) {
        Container source = access().nativeContainer();
        Container destination = target.access().nativeContainer();
        if (source == null || destination == null) throw new IllegalStateException("Transfer requires two unsided native containers");
        if (source == destination && index == target.index) return 0;
        ItemStack beforeSource = source.getItem(index).copy();
        ItemStack beforeTarget = destination.getItem(target.index).copy();
        if (beforeSource.isEmpty() || !beforeTarget.isEmpty() && !ItemStack.isSameItemSameComponents(beforeSource, beforeTarget)) {
            return 0;
        }
        int room = destination.getMaxStackSize(beforeSource) - beforeTarget.getCount();
        int amount = Math.min(Math.min(count, beforeSource.getCount()), room);
        if (amount <= 0) return 0;
        ItemStack moved = beforeSource.copyWithCount(amount);
        if (!source.canTakeItem(destination, index, moved) || !destination.canPlaceItem(target.index, moved)) return 0;

        try {
            write(source, index, beforeSource.copyWithCount(beforeSource.getCount() - amount));
            write(destination, target.index, beforeSource.copyWithCount(beforeTarget.getCount() + amount));
        } catch (RuntimeException failure) {
            restore(destination, target.index, beforeTarget, failure);
            restore(source, index, beforeSource, failure);
            throw failure;
        }
        return amount;
    }

    private static void write(Container container, int slot, ItemStack stack) {
        container.setItem(slot, stack.copy());
        if (!ItemStack.matches(container.getItem(slot), stack)) throw new IllegalStateException("Container rejected slot " + slot);
        container.setChanged();
    }

    private static void restore(Container container, int slot, ItemStack stack, RuntimeException failure) {
        try {
            if (!ItemStack.matches(container.getItem(slot), stack)) write(container, slot, stack);
        } catch (RuntimeException rollback) {
            failure.addSuppressed(rollback);
        }
    }

    private void requireCapacity(ScriptInventory.Access access, ItemStack stack) {
        int limit = access.nativeContainer() == null ? Math.min(access.handler().getSlotLimit(index), stack.getMaxStackSize())
                : access.nativeContainer().getMaxStackSize(stack);
        if (stack.getCount() > limit) throw new IllegalArgumentException("Count exceeds item stack size");
    }

    private void replace(ScriptInventory.Access access, ItemStack stack) {
        if (!access.canReplace()) throw new IllegalStateException("Slot only supports capability insertion and extraction");
        if (access.nativeContainer() != null) {
            write(access.nativeContainer(), index, stack);
            return;
        }
        ((IItemHandlerModifiable) access.handler()).setStackInSlot(index, stack.copy());
        if (!ItemStack.matches(access.handler().getStackInSlot(index), stack)) {
            throw new IllegalStateException("Inventory rejected slot " + index);
        }
    }

    private ScriptInventory.Access access() {
        ScriptInventory.Access access = inventory.access();
        if (index >= access.handler().getSlots()) throw new IllegalArgumentException("Inventory slot does not exist: " + index);
        return access;
    }
}

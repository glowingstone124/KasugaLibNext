package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Provides script item lookup, inventory access, and slot operations. */
public final class ScriptItems implements ReusableScriptHandle {
    private record SlotAddress(ScriptInventory.Address inventory, int index) {}

    private final ScriptGame game;
    private final GameHandles<ResourceLocation, ScriptItem> items = new GameHandles<>();
    private final GameHandles<ScriptInventory.Address, ScriptInventory> inventories = new GameHandles<>();
    private final GameHandles<SlotAddress, ScriptItemSlot> slots = new GameHandles<>();

    ScriptItems(ScriptGame game) { this.game = game; }

    /**
     * Returns a handle for an item type.
     *
     * @param id the item resource location
     * @return the item handle
     */
    @Api
    public ScriptItem type(String id) {
        game.requireOwner();
        game.runtime.server();
        return items.get(GameData.id(id), key -> new ScriptItem(game, key));
    }

    /**
     * Returns a handle for a player's inventory slot.
     *
     * @param player the player UUID
     * @param slot the zero-based slot index
     * @return the item-slot handle
     */
    @Api
    public ScriptItemSlot slot(String player, int slot) {
        return playerInventory(player).slot(slot);
    }

    /**
     * Reports a player's inventory to a callback.
     *
     * @param player the player UUID
     * @param callback the callback receiving the inventory snapshot
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void inventory(String player, ScriptFunction callback) throws ScriptException {
        playerInventory(player).get(callback);
    }

    /**
     * Returns a handle for a player's inventory.
     *
     * @param player the player UUID
     * @return the player inventory handle
     */
    @Api
    public ScriptInventory playerInventory(String player) {
        return inventory(new ScriptInventory.PlayerAddress(UUID.fromString(player)));
    }

    /**
     * Returns an unsided block inventory handle.
     *
     * @param dimension the dimension resource location
     * @param x the block X coordinate
     * @param y the block Y coordinate
     * @param z the block Z coordinate
     * @return the block inventory handle
     */
    @Api
    public ScriptInventory blockInventory(String dimension, int x, int y, int z) {
        return blockInventory(GameData.id(dimension), new BlockPos(x, y, z), null);
    }

    /**
     * Returns a sided block inventory handle.
     *
     * @param dimension the dimension resource location
     * @param x the block X coordinate
     * @param y the block Y coordinate
     * @param z the block Z coordinate
     * @param side the capability side name
     * @return the block inventory handle
     */
    @Api
    public ScriptInventory blockInventory(String dimension, int x, int y, int z, String side) {
        return blockInventory(GameData.id(dimension), new BlockPos(x, y, z), side(side));
    }

    ScriptInventory blockInventory(ResourceLocation dimension, BlockPos position, @Nullable Direction side) {
        return inventory(new ScriptInventory.BlockAddress(dimension, position.immutable(), side));
    }

    /**
     * Returns an unsided entity inventory handle.
     *
     * @param dimension the dimension resource location
     * @param entity the entity UUID
     * @return the entity inventory handle
     */
    @Api
    public ScriptInventory entityInventory(String dimension, String entity) {
        return entityInventory(GameData.id(dimension), UUID.fromString(entity), null);
    }

    /**
     * Returns a sided entity inventory handle.
     *
     * @param dimension the dimension resource location
     * @param entity the entity UUID
     * @param side the capability side name
     * @return the entity inventory handle
     */
    @Api
    public ScriptInventory entityInventory(String dimension, String entity, String side) {
        return entityInventory(GameData.id(dimension), UUID.fromString(entity), side(side));
    }

    ScriptInventory entityInventory(ResourceLocation dimension, UUID entity, @Nullable Direction side) {
        return inventory(new ScriptInventory.EntityAddress(dimension, entity, side));
    }

    private ScriptInventory inventory(ScriptInventory.Address address) {
        game.requireOwner();
        game.runtime.server();
        return inventories.get(address, key -> new ScriptInventory(game, key));
    }

    ScriptItemSlot slot(ScriptInventory inventory, int index) {
        game.requireOwner();
        if (index < 0) throw new IllegalArgumentException("Inventory slot cannot be negative");
        return slots.get(new SlotAddress(inventory.address, index), ignored -> new ScriptItemSlot(inventory, index));
    }

    /**
     * Reports the currently open menu for a player.
     *
     * @param player the player UUID
     * @param callback the callback receiving the menu snapshot or {@code null}
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void menu(String player, ScriptFunction callback) throws ScriptException {
        UUID id = UUID.fromString(player);
        game.runtime.server();
        game.call(callback, () -> {
            ServerPlayer viewer = game.runtime.player(id);
            return viewer.containerMenu == viewer.inventoryMenu ? null : menuSnapshot(viewer, viewer.containerMenu);
        });
    }

    /**
     * Closes the currently open non-inventory menu for a player.
     *
     * @param player the player UUID
     * @param callback the callback receiving whether a menu was closed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void closeMenu(String player, ScriptFunction callback) throws ScriptException {
        UUID id = UUID.fromString(player);
        game.runtime.server();
        game.call(callback, () -> {
            ServerPlayer viewer = game.runtime.player(id);
            if (viewer.containerMenu == viewer.inventoryMenu) return false;
            viewer.closeContainer();
            return true;
        });
    }

    static Map<String, Object> menuSnapshot(ServerPlayer player, AbstractContainerMenu menu) {
        return menuSnapshot(player, menu, menuType(menu));
    }

    static Map<String, Object> menuSnapshot(ServerPlayer player, AbstractContainerMenu menu, @Nullable ResourceLocation type) {
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("player", player.getStringUUID());
        fields.put("menuId", menu.containerId);
        fields.put("slots", menu.slots.size());
        if (type != null) fields.put("type", type.toString());
        return fields;
    }

    static @Nullable ResourceLocation menuType(AbstractContainerMenu menu) {
        try {
            return BuiltInRegistries.MENU.getKey(menu.getType());
        } catch (UnsupportedOperationException unregistered) {
            // Some vanilla menus open through a dedicated packet and have no registry type.
            return null;
        }
    }

    static Direction side(String name) {
        Direction side = Direction.byName(name);
        if (side == null || !side.getName().equals(name)) throw new IllegalArgumentException("Unknown inventory side: " + name);
        return side;
    }

    /**
     * Registers an item event listener.
     *
     * @param id the item resource location
     * @param event the item event name
     * @param callback the listener callback
     * @return the listener subscription ID
     * @throws ScriptException if the callback cannot be registered
     */
    @Api
    public int on(String id, String event, ScriptFunction callback) throws ScriptException {
        return game.events().on("item." + event, id, callback);
    }

    /**
     * Registers an item event interceptor.
     *
     * @param id the item resource location
     * @param event the item event name
     * @param callback the interceptor callback
     * @return the interceptor subscription ID
     * @throws ScriptException if the callback cannot be registered
     */
    @Api
    public int intercept(String id, String event, ScriptFunction callback) throws ScriptException {
        return game.events().intercept("item." + event, id, callback);
    }

    /**
     * Registers a behavior callback for a script item.
     *
     * @param id the item resource location
     * @param hook the behavior hook name
     * @param callback the behavior callback
     * @return the behavior subscription ID
     * @throws ScriptException if the callback cannot be registered
     */
    @Api
    public int behavior(String id, String hook, ScriptFunction callback) throws ScriptException {
        return game.behavior(ScriptContentKind.ITEM, id, hook, callback);
    }
}

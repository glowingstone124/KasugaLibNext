package cn.kycraft.lattice.content.equipment;

import cn.kycraft.lattice.registration.lattice.equipment.*;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Fixed physical slots. No implicit devices are manufactured by a host block. */
public class DeviceInventory {
    /**
     * NBT list key for serialized occupied starting slots and their items.
     */
    public static final String KEY = "Devices";

    /**
     * Describes one installed item at its starting slot. Device data is copied at construction and on access.
     *
     * @param slot zero-based starting slot
     * @param id persistent identity of the physical device
     * @param type definition carried by the installed item
     * @param data snapshot of the item's durable state
     */
    public record Entry(int slot, UUID id, DeviceReg<?> type, CompoundTag data) {
        /**
         * Stores installation metadata with a private copy of the supplied state.
         *
         * @param slot zero-based starting slot
         * @param id device identity
         * @param type installed definition
         * @param data durable state to copy
         */
        public Entry {
            data = data.copy();
        }

        /**
         * Copies the entry state so callers can edit their own snapshot.
         *
         * @return a fresh NBT copy
         */
        @Override
        public CompoundTag data() {
            return data.copy();
        }
    }

    private final ItemStack[] stacks;
    private final DeviceContainerReg layout;
    private final int[] starts;

    private record Runtime(DeviceReg<?> type, InstalledDevice device) {}

    private final Map<UUID, Runtime> stationary = new HashMap<>();

    /**
     * Shared by all menus observing this stationary container. Moving devices belong to TDS.
     *
     * The first lookup creates the runtime from the installed item's definition, identity and saved data.
     *
     * @param id identity of an installed device
     * @return the cached runtime for that physical unit
     * @throws IllegalArgumentException if no installed entry carries the identity
     */
    public InstalledDevice stationaryRuntime(UUID id) {
        var entry =
                entries().stream()
                        .filter(e -> e.id().equals(id))
                        .findFirst()
                        .orElseThrow(() -> new IllegalArgumentException("设备已卸载"));
        return stationary
                .computeIfAbsent(
                        id,
                        key ->
                                new Runtime(
                                        entry.type(),
                                        entry.type().factory().apply(key, entry.data())))
                .device();
    }

    /**
     * Saves each cached runtime to its installed stack, closes it, then clears the stationary cache.
     */
    public void closeRuntimes() {
        stationary.forEach(
                (id, runtime) -> {
                    state(id, runtime.device().save());
                    runtime.device().close();
                });
        stationary.clear();
    }

    /**
     * Creates empty physical slots for one layout.
     *
     * @param layout mount definition whose capacity fixes the inventory size
     * @throws NullPointerException if the layout is null
     */
    public DeviceInventory(DeviceContainerReg layout) {
        this.layout = Objects.requireNonNull(layout);
        stacks = new ItemStack[layout.capacity()];
        starts = new int[stacks.length];
        Arrays.fill(starts, -1);
    }

    /**
     * Returns the layout used to validate device roles, spans and fixed mounts.
     *
     * @return the inventory's original mount definition
     */
    public DeviceContainerReg layout() {
        return layout;
    }

    /**
     * Resolves any slot covered by an installed unit to its starting slot.
     *
     * @param slot zero-based physical slot
     * @return the start of that unit, or the argument for an empty slot
     * @throws IllegalArgumentException if the slot is outside the inventory
     */
    public int origin(int slot) {
        check(slot);
        return starts[slot] < 0 ? slot : starts[slot];
    }

    /**
     * Tests the physical slot, including continuation slots of a multi-unit device.
     *
     * @param slot zero-based physical slot
     * @return true when an installed device covers the slot
     * @throws IllegalArgumentException if the slot is outside the inventory
     */
    public boolean occupied(int slot) {
        check(slot);
        return starts[slot] >= 0;
    }

    /**
     * Checks role, fixed-definition identity and contiguous free space starting at the given slot.
     *
     * @param slot proposed first slot
     * @param type device definition to mount
     * @return true when its whole span can be installed there
     */
    public boolean fits(int slot, DeviceReg<?> type) {
        if (slot < 0
                || slot >= size()
                || type.role() != layout.role()
                || layout.fixed() != null && type != layout.fixed()) return false;
        int end = slot + layout.span(type);
        if (end > size()) return false;
        for (int i = slot; i < end; i++) if (occupied(i)) return false;
        return true;
    }

    /**
     * Checks the carrier definitions in occupied starting slots.
     *
     * @return true when any installed item opts into stationary world ticks
     */
    public boolean needsWorldTick() {
        for (var stack : stacks)
            if (stack != null
                    && stack.getItem() instanceof DeviceReg.Carrier item
                    && item.type().ticksInWorld()) return true;
        return false;
    }

    /**
     * Ticks each world-ticking device through its stationary runtime, consuming each device's persistence-dirty signal after its tick.
     *
     * @param level server level that owns the host
     * @param pos host block position
     * @return true when at least one ticked device reported a persistence change
     */
    public boolean worldTick(
            net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos pos) {
        boolean dirty = false;
        for (var stack : stacks) {
            if (stack == null
                    || !(stack.getItem() instanceof DeviceReg.Carrier item)
                    || !item.type().ticksInWorld()) continue;
            var device = stationaryRuntime(DeviceStack.identity(stack));
            device.worldTick(level, pos);
            dirty |= device.consumePersistenceDirty();
        }
        return dirty;
    }

    /**
     * Reads the physical capacity, including empty and continuation slots.
     *
     * @return the number of slots in this inventory
     */
    public int size() {
        return stacks.length;
    }

    /**
     * Looks up the installed item from any slot it covers.
     *
     * @param slot zero-based physical slot
     * @return a copy of the stored item, or the empty stack for a vacant slot
     * @throws IllegalArgumentException if the slot is outside the inventory
     */
    public ItemStack item(int slot) {
        check(slot);
        slot = origin(slot);
        return stacks[slot] == null ? ItemStack.EMPTY : stacks[slot].copy();
    }

    /**
     * Resolves the device's custom name (up to 80 characters) or its definition title.
     *
     * @param slot any slot covered by the device
     * @return the display name, or an empty string for a vacant slot
     * @throws IllegalArgumentException if the slot is outside the inventory
     */
    public String title(int slot) {
        var stack = stacks[origin(slot)];
        if (stack == null) return "";
        var name = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
        return name == null
                ? ((DeviceReg.Carrier) stack.getItem()).type().title()
                : name.getString(80);
    }

    /**
     * Lists installed devices in ascending starting-slot order, assigning an identity to an item that lacks one.
     *
     * @return an immutable list of entries with copied durable state
     */
    public List<Entry> entries() {
        var result = new ArrayList<Entry>();
        for (int i = 0; i < stacks.length; i++)
            if (stacks[i] != null && stacks[i].getItem() instanceof DeviceReg.Carrier item)
                result.add(
                        new Entry(
                                i,
                                DeviceStack.identity(stacks[i]),
                                item.type(),
                                DeviceStack.state(stacks[i])));
        return List.copyOf(result);
    }

    /**
     * Copies a single carrier item into a contiguous free span and retains or creates its device identity.
     *
     * @param slot first physical slot for the item
     * @param stack one device carrier item
     * @throws IllegalArgumentException if the slot, stack, mount, span or device identity cannot be accepted
     */
    public void insert(int slot, ItemStack stack) {
        check(slot);
        if (stacks[slot] != null && !stacks[slot].isEmpty())
            throw new IllegalArgumentException("槽位已占用");
        if (!(stack.getItem() instanceof DeviceReg.Carrier item) || stack.getCount() != 1)
            throw new IllegalArgumentException("设备类型与槽位不匹配");
        int span = layout.span(item.type());
        if (!fits(slot, item.type())) throw new IllegalArgumentException("连续安装位不足");
        var copy = stack.copy();
        var id = DeviceStack.identity(copy);
        if (entries().stream().anyMatch(e -> e.id().equals(id)))
            throw new IllegalArgumentException("设备身份已安装");
        stacks[slot] = copy;
        Arrays.fill(starts, slot, slot + span, slot);
    }

    /**
     * Removes a whole device from any covered slot. A cached runtime saves its state and receives its removal callback before the span is freed.
     *
     * @param slot zero-based physical slot
     * @return the removed item with durable state, or the empty stack for a vacant slot
     * @throws IllegalArgumentException if the slot is outside the inventory
     */
    public ItemStack remove(int slot) {
        check(slot);
        slot = origin(slot);
        var item = stacks[slot];
        if (item == null) return ItemStack.EMPTY;
        var runtime = stationary.remove(DeviceStack.identity(item));
        if (runtime != null) {
            DeviceStack.state(item, runtime.device().save());
            runtime.device().removed();
        }
        stacks[slot] = null;
        for (int i = slot; i < size() && starts[i] == slot; i++) starts[i] = -1;
        return item;
    }

    /**
     * Writes a copy of durable device state to the matching installed stack.
     *
     * @param id physical device identity
     * @param value state to store
     * @throws IllegalArgumentException if the device is no longer installed
     */
    public void state(UUID id, CompoundTag value) {
        for (var stack : stacks)
            if (stack != null && !stack.isEmpty() && DeviceStack.identity(stack).equals(id)) {
                DeviceStack.state(stack, value);
                return;
            }
        throw new IllegalArgumentException("设备已卸载");
    }

    /**
     * Assigns a fresh UUID to the installed item. An existing stationary runtime is saved, closed and recreated under the new identity.
     *
     * @param slot any slot covered by the device
     * @return the newly assigned identity
     * @throws IllegalArgumentException if the slot is out of range or empty
     */
    public UUID reissueId(int slot) {
        check(slot);
        slot = origin(slot);
        var stack = stacks[slot];
        if (stack == null || stack.isEmpty()) throw new IllegalArgumentException("槽位为空");
        var previous = DeviceStack.identity(stack);
        var fresh = UUID.randomUUID();
        DeviceStack.identity(stack, fresh);
        var runtime = stationary.remove(previous);
        if (runtime != null) {
            var saved = runtime.device().save();
            DeviceStack.state(stack, saved);
            runtime.device().close();
            stationary.put(
                    fresh,
                    new Runtime(runtime.type(), runtime.type().factory().apply(fresh, saved)));
        }
        return fresh;
    }

    /**
     * At a removable mount, transfers an installed unit into the player's inventory or installs one item from their main hand. An occupied unit stays mounted when the inventory is full.
     *
     * @param player player exchanging the item
     * @param slot physical slot to operate
     * @return the user-facing result of the exchange
     * @throws IllegalArgumentException if the slot, mount or held device cannot accept the exchange
     */
    public String exchange(Player player, int slot) {
        check(slot);
        if (layout.fixed() != null) throw new IllegalArgumentException("请拆下整台设备");
        slot = origin(slot);
        if (occupied(slot)) {
            flushStationary();
            var copy = stacks[slot].copy();
            if (!player.getInventory().add(copy)) return "背包已满，未卸载设备";
            remove(slot);
            return "已卸载，身份和设备数据保留";
        }
        var held = player.getMainHandItem();
        if (held.isEmpty()) return "请手持设备物品";
        var one = held.copyWithCount(1);
        insert(slot, one);
        held.consume(1, player);
        return "已安装设备";
    }

    private void flushStationary() {
        stationary.forEach((id, runtime) -> state(id, runtime.device().save()));
    }

    /**
     * Flushes cached runtime state, then writes one slot/item row for each occupied start under {@link #KEY}.
     *
     * @param root compound receiving the device list
     * @param registries registry lookup for encoding item stacks
     */
    public void write(CompoundTag root, HolderLookup.Provider registries) {
        flushStationary();
        var list = new ListTag();
        for (int i = 0; i < stacks.length; i++)
            if (stacks[i] != null && !stacks[i].isEmpty()) {
                var row = new CompoundTag();
                row.putInt("Slot", i);
                row.put("Item", stacks[i].save(registries));
                list.add(row);
            }
        root.put(KEY, list);
    }

    /**
     * Builds a replacement layout from serialized rows. Matching cached identities and definition instances are restored from the new state; removed or changed devices receive their removal callback.
     *
     * @param root compound containing the device list
     * @param registries registry lookup for decoding item stacks
     * @throws IllegalArgumentException if an item cannot be decoded or installed into the layout
     */
    public void read(CompoundTag root, HolderLookup.Provider registries) {
        var next = new DeviceInventory(layout);
        for (var raw : root.getList(KEY, Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) raw;
            var item =
                    ItemStack.parse(registries, row.getCompound("Item"))
                            .orElseThrow(() -> new IllegalArgumentException("无效设备物品"));
            next.insert(row.getInt("Slot"), item);
        }
        var present = next.entries();
        var runtimes = stationary.entrySet().iterator();
        while (runtimes.hasNext()) {
            var current = runtimes.next();
            var match =
                    present.stream()
                            .filter(
                                    e ->
                                            e.id().equals(current.getKey())
                                                    && e.type() == current.getValue().type())
                            .findFirst();
            if (match.isEmpty()) {
                current.getValue().device().removed();
                runtimes.remove();
            } else {
                var entry = match.get();
                current.getValue().device().close();
                current.setValue(
                        new Runtime(
                                entry.type(),
                                entry.type().factory().apply(entry.id(), entry.data())));
            }
        }
        System.arraycopy(next.stacks, 0, stacks, 0, stacks.length);
        System.arraycopy(next.starts, 0, starts, 0, starts.length);
    }

    private void check(int slot) {
        if (slot < 0 || slot >= size()) throw new IllegalArgumentException("无效槽位");
    }
}

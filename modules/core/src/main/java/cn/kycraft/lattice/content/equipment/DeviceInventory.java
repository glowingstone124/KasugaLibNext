package cn.kycraft.lattice.content.equipment;

import cn.kycraft.lattice.registration.lattice.equipment.*;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/** Fixed physical slots. No implicit devices are manufactured by a host block. */
public class DeviceInventory {
    public static final String KEY = "Devices";

    public record Entry(int slot, UUID id, DeviceReg<?> type, CompoundTag data) {
        public Entry {
            data = data.copy();
        }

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

    /** Shared by all menus observing this stationary container. Moving devices belong to TDS. */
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

    public void closeRuntimes() {
        stationary.forEach(
                (id, runtime) -> {
                    state(id, runtime.device().save());
                    runtime.device().close();
                });
        stationary.clear();
    }

    public DeviceInventory(DeviceContainerReg layout) {
        this.layout = Objects.requireNonNull(layout);
        stacks = new ItemStack[layout.capacity()];
        starts = new int[stacks.length];
        Arrays.fill(starts, -1);
    }

    public DeviceContainerReg layout() {
        return layout;
    }

    public int origin(int slot) {
        check(slot);
        return starts[slot] < 0 ? slot : starts[slot];
    }

    public boolean occupied(int slot) {
        check(slot);
        return starts[slot] >= 0;
    }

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

    public boolean needsWorldTick() {
        for (var stack : stacks)
            if (stack != null
                    && stack.getItem() instanceof DeviceReg.Carrier item
                    && item.type().ticksInWorld()) return true;
        return false;
    }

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

    public int size() {
        return stacks.length;
    }

    public ItemStack item(int slot) {
        check(slot);
        slot = origin(slot);
        return stacks[slot] == null ? ItemStack.EMPTY : stacks[slot].copy();
    }

    public String title(int slot) {
        var stack = stacks[origin(slot)];
        if (stack == null) return "";
        var name = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
        return name == null
                ? ((DeviceReg.Carrier) stack.getItem()).type().title()
                : name.getString(80);
    }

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

    public void state(UUID id, CompoundTag value) {
        for (var stack : stacks)
            if (stack != null && !stack.isEmpty() && DeviceStack.identity(stack).equals(id)) {
                DeviceStack.state(stack, value);
                return;
            }
        throw new IllegalArgumentException("设备已卸载");
    }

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

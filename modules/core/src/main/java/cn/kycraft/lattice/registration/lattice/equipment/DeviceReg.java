package cn.kycraft.lattice.registration.lattice.equipment;

import cn.kycraft.lattice.content.equipment.InstalledDevice;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.*;
import java.util.function.*;

/** One device definition shared by portable and placeable forms. No dependency on Create. */
public class DeviceReg<R extends InstalledDevice> {
    public enum Role {
        EQUIPMENT,
        INSTRUMENT,
        MACHINERY
    }

    public interface Carrier {
        DeviceReg<?> type();
    }

    private static final Map<ResourceLocation, DeviceReg<?>> TYPES = new LinkedHashMap<>();
    private final ResourceLocation id;
    private final String title;
    private final Role role;
    private final BiFunction<UUID, CompoundTag, R> factory;
    private final int units;
    private final boolean worldTick;

    public DeviceReg(
            ResourceLocation id,
            String title,
            Role role,
            int units,
            BiFunction<UUID, CompoundTag, R> factory,
            boolean worldTick) {
        this.id = Objects.requireNonNull(id);
        this.title = Objects.requireNonNull(title);
        this.role = Objects.requireNonNull(role);
        this.factory = Objects.requireNonNull(factory);
        if (units < 1 || units > 64) throw new IllegalArgumentException("Invalid mount height");
        this.units = units;
        this.worldTick = worldTick;
    }

    public static synchronized <D extends DeviceReg<?>> D register(D definition) {
        if (TYPES.putIfAbsent(definition.id(), definition) != null)
            throw new IllegalArgumentException("Duplicate equipment " + definition.id());
        return definition;
    }

    public static DeviceReg<?> find(ResourceLocation id) {
        return TYPES.get(id);
    }

    public static Collection<DeviceReg<?>> values() {
        return List.copyOf(TYPES.values());
    }

    public ResourceLocation id() {
        return id;
    }

    public String title() {
        return title;
    }

    public Role role() {
        return role;
    }

    public int units() {
        return units;
    }

    public boolean ticksInWorld() {
        return worldTick;
    }

    public BiFunction<UUID, CompoundTag, R> factory() {
        return factory;
    }

    public DeferredItem<Portable> item(DeferredRegister.Items items) {
        return items.register(id.getPath(), () -> new Portable(this));
    }

    public DeferredItem<Placeable> blockItem(
            DeferredRegister.Items items, String name, Supplier<? extends Block> block) {
        return items.register(name, () -> new Placeable(block.get(), this));
    }

    public static final class Portable extends Item implements Carrier {
        private final DeviceReg<?> type;

        public Portable(DeviceReg<?> type) {
            super(new Properties().stacksTo(1));
            this.type = type;
        }

        public DeviceReg<?> type() {
            return type;
        }
    }

    public static final class Placeable extends BlockItem implements Carrier {
        private final DeviceReg<?> type;

        public Placeable(Block block, DeviceReg<?> type) {
            super(block, new Properties().stacksTo(1));
            this.type = type;
        }

        public DeviceReg<?> type() {
            return type;
        }
    }
}

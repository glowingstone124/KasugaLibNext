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

/**
 * One device definition shared by portable and placeable forms. No dependency on Create.
 *
 * @param <R> runtime implementation created for an installed unit
 */
public class DeviceReg<R extends InstalledDevice> {
    /**
     * Physical mount category checked by {@link DeviceContainerReg#span(DeviceReg)}.
     */
    public enum Role {
        /**
         * Equipment category accepted by an equipment rack.
         */
        EQUIPMENT,
        /**
         * Instrument category accepted by an instrument mount.
         */
        INSTRUMENT,
        /**
         * Machinery category for mounts declared with the same role.
         */
        MACHINERY
    }

    /**
     * Item-side link between an inventory stack and its device definition.
     */
    public interface Carrier {
        /**
         * Identifies the definition carried by this item.
         *
         * @return the definition used for installation
         */
        DeviceReg<?> type();
    }

    private static final Map<ResourceLocation, DeviceReg<?>> TYPES = new LinkedHashMap<>();
    private final ResourceLocation id;
    private final String title;
    private final Role role;
    private final BiFunction<UUID, CompoundTag, R> factory;
    private final int units;
    private final boolean worldTick;

    /**
     * Describes one physical device; call {@link #register(DeviceReg)} to index the definition by ID.
     *
     * @param id registry key for the definition
     * @param title default display title
     * @param role compatible mount category
     * @param units height in mounting units, from one through 64
     * @param factory creates a runtime from its persistent UUID and durable state
     * @param worldTick whether a stationary host should tick the runtime
     * @throws NullPointerException if the ID, title, role or factory is null
     * @throws IllegalArgumentException if the mount height is outside the supported range
     */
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

    /**
     * Indexes a definition by its unique resource ID.
     *
     * @param <D> concrete definition type
     * @param definition definition to register
     * @return the supplied definition
     * @throws IllegalArgumentException if the ID was already registered
     */
    public static synchronized <D extends DeviceReg<?>> D register(D definition) {
        if (TYPES.putIfAbsent(definition.id(), definition) != null)
            throw new IllegalArgumentException("Duplicate equipment " + definition.id());
        return definition;
    }

    /**
     * Looks up a definition in the equipment registry.
     *
     * @param id registered device key
     * @return the definition, or null if the key is unknown
     */
    public static DeviceReg<?> find(ResourceLocation id) {
        return TYPES.get(id);
    }

    /**
     * Copies registered definitions in insertion order.
     *
     * @return an immutable snapshot of registered definitions
     */
    public static Collection<DeviceReg<?>> values() {
        return List.copyOf(TYPES.values());
    }

    /**
     * Identifies this definition in the equipment registry.
     *
     * @return the resource key supplied at construction
     */
    public ResourceLocation id() {
        return id;
    }

    /**
     * Provides the fallback name for a device item without a custom name.
     *
     * @return the definition's display title
     */
    public String title() {
        return title;
    }

    /**
     * Identifies the kind of physical mount this device accepts.
     *
     * @return the registered mount role
     */
    public Role role() {
        return role;
    }

    /**
     * Returns the device's normal span in a multi-slot mount.
     *
     * @return the mounting height supplied at construction
     */
    public int units() {
        return units;
    }

    /**
     * Reports whether a stationary host should advance the runtime on server ticks.
     *
     * @return the stationary world-tick flag
     */
    public boolean ticksInWorld() {
        return worldTick;
    }

    /**
     * Supplies the factory used to start or restore an installed unit.
     *
     * @return the factory taking a device UUID and its durable state
     */
    public BiFunction<UUID, CompoundTag, R> factory() {
        return factory;
    }

    /**
     * Schedules a non-stackable portable item under the path part of the device ID.
     *
     * @param items items register that supplies the namespace
     * @return deferred reference to the portable item
     */
    public DeferredItem<Portable> item(DeferredRegister.Items items) {
        return items.register(id.getPath(), () -> new Portable(this));
    }

    /**
     * Schedules a non-stackable block item carrying this definition.
     *
     * @param items items register for the entry
     * @param name item path in that register
     * @param block supplier resolved when the entry is created
     * @return deferred reference to the placeable device item
     */
    public DeferredItem<Placeable> blockItem(
            DeferredRegister.Items items, String name, Supplier<? extends Block> block) {
        return items.register(name, () -> new Placeable(block.get(), this));
    }

    /**
     * Single-item portable form that carries a specific device definition.
     */
    public static final class Portable extends Item implements Carrier {
        private final DeviceReg<?> type;

        /**
         * Creates a portable carrier with a maximum stack size of one.
         *
         * @param type definition exposed by this item
         */
        public Portable(DeviceReg<?> type) {
            super(new Properties().stacksTo(1));
            this.type = type;
        }

        /**
         * Returns the definition associated with this portable item.
         *
         * @return the definition supplied at construction
         */
        public DeviceReg<?> type() {
            return type;
        }
    }

    /**
     * Single-item block form whose placed equipment can share a definition with a portable form.
     */
    public static final class Placeable extends BlockItem implements Carrier {
        private final DeviceReg<?> type;

        /**
         * Creates a block item with a maximum stack size of one.
         *
         * @param block block placed by the item
         * @param type equipment definition carried by the item
         */
        public Placeable(Block block, DeviceReg<?> type) {
            super(block, new Properties().stacksTo(1));
            this.type = type;
        }

        /**
         * Returns the definition associated with this block item.
         *
         * @return the definition supplied at construction
         */
        public DeviceReg<?> type() {
            return type;
        }
    }
}

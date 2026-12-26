package cn.kycraft.lattice.content.equipment;

import static org.junit.jupiter.api.Assertions.*;

import cn.kycraft.lattice.registration.lattice.equipment.DeviceContainerReg;
import cn.kycraft.lattice.registration.lattice.equipment.DeviceReg;

import net.minecraft.SharedConstants;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.*;

class DeviceInventoryTest {
    private static final RegistryAccess REGISTRIES =
            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    private static final List<Probe> CREATED = new ArrayList<>();
    private static DeviceReg<Probe> TYPE;
    private static DeviceReg.Portable ITEM;

    private static final class Probe implements InstalledDevice {
        final UUID id;
        int value;
        boolean closed;
        boolean removed;

        Probe(UUID id, CompoundTag data) {
            this.id = id;
            this.value = data.getInt("Value");
            CREATED.add(this);
        }

        @Override
        public CompoundTag save() {
            var tag = new CompoundTag();
            tag.putInt("Value", value);
            return tag;
        }

        @Override
        public void close() {
            closed = true;
        }

        @Override
        public void removed() {
            removed = true;
            close();
        }
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var id = ResourceLocation.parse("lattice_test:probe");
        TYPE = new DeviceReg<>(id, "Probe", DeviceReg.Role.EQUIPMENT, 1, Probe::new, false);
        var items = (MappedRegistry<Item>) BuiltInRegistries.ITEM;
        if (!items.containsKey(id)) {
            items.unfreeze();
            try {
                ITEM = Registry.register(items, id, new DeviceReg.Portable(TYPE));
            } finally {
                items.freeze();
            }
        } else {
            ITEM = (DeviceReg.Portable) items.get(id);
        }
    }

    @Test
    void reissueIdUpdatesStationaryRuntimeKeyAndPreservesState() {
        CREATED.clear();
        var inv = new DeviceInventory(DeviceContainerReg.rack(2));
        var stack = new ItemStack(ITEM);
        var originalId = DeviceStack.identity(stack);
        inv.insert(0, stack);

        var first = (Probe) inv.stationaryRuntime(originalId);
        first.value = 42;

        var fresh = inv.reissueId(0);
        assertNotEquals(originalId, fresh);
        assertTrue(first.closed);
        assertFalse(first.removed);

        var tag = new CompoundTag();
        assertDoesNotThrow(() -> inv.write(tag, REGISTRIES));

        var replacement = (Probe) inv.stationaryRuntime(fresh);
        assertEquals(fresh, replacement.id);
        assertEquals(42, replacement.value);
        assertNotSame(first, replacement);
    }

    @Test
    void readReloadsActiveMatchingRuntimesAndRemovesMissingOnes() {
        CREATED.clear();
        var inv = new DeviceInventory(DeviceContainerReg.rack(2));
        var stackA = new ItemStack(ITEM);
        var stackB = new ItemStack(ITEM);
        var idA = DeviceStack.identity(stackA);
        var idB = DeviceStack.identity(stackB);
        inv.insert(0, stackA);
        inv.insert(1, stackB);

        var oldA = (Probe) inv.stationaryRuntime(idA);
        var oldB = (Probe) inv.stationaryRuntime(idB);
        oldA.value = 7;

        // Build a saved snapshot with A updated to 99 and B removed.
        var disk = new DeviceInventory(DeviceContainerReg.rack(2));
        var updatedA = new ItemStack(ITEM);
        DeviceStack.identity(updatedA, idA);
        var state = new CompoundTag();
        state.putInt("Value", 99);
        DeviceStack.state(updatedA, state);
        disk.insert(0, updatedA);
        var tag = new CompoundTag();
        disk.write(tag, REGISTRIES);

        inv.read(tag, REGISTRIES);

        assertTrue(oldA.closed);
        assertFalse(oldA.removed);
        assertTrue(oldB.removed);

        var reloadedA = (Probe) inv.stationaryRuntime(idA);
        assertNotSame(oldA, reloadedA);
        assertEquals(99, reloadedA.value);
        assertThrows(IllegalArgumentException.class, () -> inv.stationaryRuntime(idB));
    }
}

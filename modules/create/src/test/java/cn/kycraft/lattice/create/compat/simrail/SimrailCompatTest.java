package cn.kycraft.lattice.create.compat.simrail;

import com.google.gson.JsonObject;
import com.crystaelix.simurail.api.bogey.menu.BogeyMenuManager;
import com.crystaelix.simurail.api.track.TrackTypeEntries;
import com.crystaelix.simurail.api.track.TrackTypeEntry;
import com.crystaelix.simurail.api.track.TrackTypeOverrides;
import com.simibubi.create.AllBogeyStyles;
import com.simibubi.create.content.trains.bogey.BogeySizes;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackMaterial.TrackType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import test.lattice.create.bogey.AllExampleBogey;
import test.lattice.create.track.ExampleTrackMaterial;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SimrailCompatTest {

    @Test
    void registrationsQueuedBeforeBlockBindingReachSimurail() {
        assertNotNull(BogeyMenuManager.getEntry(AllExampleBogey.STANDARD_GROUP.getEntry().id));
        TrackType track = ExampleTrackMaterial.STANDARD.getEntry().trackType;
        assertSame(track, TrackTypeEntries.getEntry(track).trackType());
    }

    @Test
    void applyBogeyPropertyOverridesAppliesDecodedEntries() {
        assertTrue(SimrailCompat.isLoaded(), "test environment should load simurail");

        JsonObject json = new JsonObject();
        json.addProperty("axle_count", 3);
        json.addProperty("wheel_radius", 0.5);

        SimrailCompat.applyBogeyPropertyOverrides(AllBogeyStyles.STANDARD, BogeySizes.SMALL, json);

        // Rebuild the same BogeyType and read the registered overrides back through its getters.
        var type = new com.crystaelix.simurail.api.bogey.BogeyType(AllBogeyStyles.STANDARD, BogeySizes.SMALL);
        assertEquals(3, type.axleCount(new CompoundTag()));
        assertEquals(0.5, type.wheelRadius(new CompoundTag()));
    }

    @Test
    void absentJsonFieldsLeaveOverridesUntouched() {
        SimrailCompat.applyBogeyPropertyOverrides(AllBogeyStyles.STANDARD, BogeySizes.LARGE, new JsonObject());

        var type = new com.crystaelix.simurail.api.bogey.BogeyType(AllBogeyStyles.STANDARD, BogeySizes.LARGE);
        // LARGE has no wheel radius override registered; the getter falls back to the block's own radius.
        assertEquals(type.block().getWheelRadius(), type.wheelRadius(new CompoundTag()));
    }

    @Test
    void registerBogeyMenuCategoryMakesEntrySelectable() {
        assertTrue(SimrailCompat.isLoaded(), "test environment should load simurail");

        ResourceLocation entryId = ResourceLocation.fromNamespaceAndPath("lattice", "compat_test_entry");
        SimrailCompat.registerBogeyMenuCategory(
                Component.literal("Compat Test"),
                new SimrailCompat.BogeyMenuEntry(entryId, AllBogeyStyles.STANDARD, BogeySizes.SMALL));

        assertNotNull(BogeyMenuManager.getEntry(entryId));
    }

    @Test
    void registerBogeyMenuCategoryUnderParentMakesEntrySelectable() {
        ResourceLocation entryId = ResourceLocation.fromNamespaceAndPath("lattice", "compat_test_child");
        SimrailCompat.registerBogeyMenuCategory(
                Component.literal("Parent"), Component.literal("Child"),
                new SimrailCompat.BogeyMenuEntry(entryId, AllBogeyStyles.STANDARD, BogeySizes.SMALL));

        assertNotNull(BogeyMenuManager.getEntry(entryId));
    }

    @Test
    void registerTrackTypeMakesSimurailRecognizeCustomTrack() {
        assertTrue(SimrailCompat.isLoaded(), "test environment should load simurail");

        TrackType custom = new TrackType(ResourceLocation.fromNamespaceAndPath("lattice", "test_track"), null);
        SimrailCompat.registerTrackType(custom, Component.literal("Test Track"), Component.literal("T"),
                false, 1.5, 5.48125 / 16, TrackMaterial.ANDESITE);

        // A registered entry is returned instead of the standard fallback; the distinctive width proves it.
        TrackTypeEntry entry = TrackTypeEntries.getEntry(custom);
        assertNotNull(entry);
        assertEquals(1.5, entry.width());

        SimrailCompat.registerTrackTypeOverride(TrackMaterial.ANDESITE, custom);
        assertEquals(custom, TrackTypeOverrides.getTrackType(TrackMaterial.ANDESITE));

        SimrailCompat.registerUniversalTrackType(custom);
        assertTrue(TrackTypeOverrides.isUniversal(custom));
    }
}

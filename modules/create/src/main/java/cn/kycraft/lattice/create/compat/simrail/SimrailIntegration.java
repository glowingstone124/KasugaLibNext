package cn.kycraft.lattice.create.compat.simrail;

import cn.kycraft.lattice.create.compat.simrail.SimrailCompat.BogeyMenuEntry;
import com.crystaelix.simurail.api.bogey.BogeyType;
import com.crystaelix.simurail.api.bogey.menu.BogeyEntry;
import com.crystaelix.simurail.api.bogey.menu.BogeyEntryCategory;
import com.crystaelix.simurail.api.bogey.menu.BogeyMenuManager;
import com.crystaelix.simurail.api.bogey.menu.BogeyParentCategory;
import com.crystaelix.simurail.api.track.TrackTypeEntries;
import com.crystaelix.simurail.api.track.TrackTypeEntry;
import com.crystaelix.simurail.api.track.TrackTypeOverrides;
import com.google.gson.JsonObject;
import com.simibubi.create.content.trains.bogey.BogeySizes;
import com.simibubi.create.content.trains.bogey.BogeyStyle;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackMaterial.TrackType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

/** Only link this class after the mod check. JVM verification resolves the menu category hierarchy. */
final class SimrailIntegration {
    private SimrailIntegration() {}

    static void applyBogeyPropertyOverrides(BogeyStyle style, BogeySizes.BogeySize size, JsonObject json) {
        SimrailCompat.applyOverrides(new BogeyType(style, size), json);
    }

    static void registerBogeyMenuCategory(Component parent, Component displayName, BogeyMenuEntry[] entries) {
        List<BogeyEntry> bogeys = new ArrayList<>(entries.length);
        for (BogeyMenuEntry entry : entries) {
            bogeys.add(new BogeyEntry(entry.id(), entry.displayName(), new BogeyType(entry.style(), entry.size())));
        }
        BogeyEntryCategory category = new BogeyEntryCategory(displayName, List.copyOf(bogeys));
        if (parent == null) {
            BogeyMenuManager.addBogeyCategory(category);
            return;
        }
        BogeyMenuManager.addBogeyCategory(new BogeyParentCategory(parent, List.of(category)));
    }

    static void registerTrackType(TrackType trackType, Component displayName, Component shortName,
                                  boolean allowInverted, double width, double height,
                                  DoubleSupplier lateralMaxSpeedFactor, DoubleSupplier verticalMaxSpeedFactor,
                                  DoubleSupplier adhesionFactor, Supplier<BlockState> trackState) {
        TrackTypeEntries.addEntry(new TrackTypeEntry(
                trackType, displayName, shortName, allowInverted, width, height,
                lateralMaxSpeedFactor, verticalMaxSpeedFactor, adhesionFactor, trackState
        ));
    }

    static void registerTrackTypeOverride(TrackMaterial material, TrackType trackType) {
        TrackTypeOverrides.setOverride(material, trackType);
    }

    static void registerUniversalTrackType(TrackType trackType) {
        TrackTypeOverrides.setUniversal(trackType);
    }
}

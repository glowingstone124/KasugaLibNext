package cn.kycraft.lattice.create.compat.simrail;

import cn.kycraft.lattice.create.compat.CompatEntry;
import cn.kycraft.lattice.create.compat.simrail.bogey_properties.PropertyBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.simibubi.create.content.trains.bogey.BogeySizes;
import com.simibubi.create.content.trains.bogey.BogeyStyle;
import com.simibubi.create.content.trains.track.TrackMaterial;
import com.simibubi.create.content.trains.track.TrackMaterial.TrackType;
import net.minecraft.Util;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Objects;
import java.util.function.DoubleSupplier;
import java.util.function.Supplier;

import static cn.kycraft.lattice.create.compat.simrail.SimrailRegistration.defer;

/**
 * Use the Create registration helpers and JSON decoder with or without Simurail. When Simurail
 * is absent, registration calls return immediately. The typed {@code applyOverrides} overloads
 * accept an existing Simurail bogey and apply its overrides immediately.
 *
 * <p>Registration calls may arrive during the registry {@code RegisterEvent} phase, when Create's
 * bogey blocks are not bound yet and constructing a {@code BogeyType} would resolve unbound
 * holders. Such calls are queued and drained just before the {@code RegisterCapabilitiesEvent}
 * stage, after registration completes. Later calls run immediately.
 */
public class SimrailCompat {

    /** True when Create Simurail is loaded. */
    public static boolean isLoaded() {
        return CompatEntry.simrailEnabled();
    }

    /**
     * Decodes a {@link PropertyBuilder} override form from JSON. Absent fields leave their
     * entries disabled; present fields fill them in. Malformed JSON throws
     * {@link IllegalStateException} via {@code getOrThrow}.
     */
    public static PropertyBuilder overridesFrom(JsonElement json) {
        return PropertyBuilder.JSON_CODEC.parse(JsonOps.INSTANCE, json).getOrThrow();
    }

    /** Decodes a {@link PropertyBuilder} override form from a JSON object. */
    public static PropertyBuilder overridesFrom(JsonObject json) {
        return overridesFrom((JsonElement) json);
    }

    /**
     * Decodes the overrides in the given JSON and applies them to the bogey type. Returns the
     * decoded form so callers can inspect which entries were present; with Simurail absent this
     * only decodes and applies nothing.
     */
    public static PropertyBuilder applyOverrides(com.crystaelix.simurail.api.bogey.BogeyType type, JsonElement json) {
        PropertyBuilder form = overridesFrom(json);
        if (isLoaded()) {
            form.applyTo(type);
        }
        return form;
    }

    /** Decodes the overrides in the given JSON object and applies them to the bogey type. */
    public static PropertyBuilder applyOverrides(com.crystaelix.simurail.api.bogey.BogeyType type, JsonObject json) {
        return applyOverrides(type, (JsonElement) json);
    }

    /**
     * Builds a simurail {@code BogeyType} from the given Create bogey style and size, then
     * decodes and applies the overrides in the JSON object to it. No-ops when Simurail is not
     * installed, so callers may invoke this unconditionally from style registration hooks.
     *
     * <p>Deferred until registration completes; see the class javadoc.
     */
    public static void applyBogeyPropertyOverrides(BogeyStyle style,
                                                   BogeySizes.BogeySize size,
                                                   JsonObject json) {
        if (!isLoaded()) {
            return;
        }
        defer(() -> SimrailIntegration.applyBogeyPropertyOverrides(style, size, json));
    }

    /**
     * Registers one {@code BogeyEntryCategory} containing the given entries with Simurail's
     * bogey menu, making those styles selectable on physics bogeys. No-ops when Simurail is not
     * installed; deferred until registration completes.
     */
    public static void registerBogeyMenuCategory(Component displayName, BogeyMenuEntry... entries) {
        if (!isLoaded()) {
            return;
        }
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(entries, "entries");
        defer(() -> SimrailIntegration.registerBogeyMenuCategory(null, displayName, entries));
    }

    /**
     * Registers a {@code BogeyParentCategory} holding one entry category, useful for grouping
     * several categories under a mod-level parent. Call once per child category; parents with
     * the same display name are separate instances. No-ops without Simurail; deferred until
     * registration completes.
     */
    public static void registerBogeyMenuCategory(Component parentDisplayName,
                                                 Component displayName,
                                                 BogeyMenuEntry... entries) {
        if (!isLoaded()) {
            return;
        }
        Objects.requireNonNull(parentDisplayName, "parentDisplayName");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(entries, "entries");
        defer(() -> SimrailIntegration.registerBogeyMenuCategory(parentDisplayName, displayName, entries));
    }

    /**
     * Registers a track type entry with simurail, so physics bogeys can pathfind on this track
     * type. Full parameter set; mirrors simurail's {@code TrackTypeEntry} record. No-ops when
     * Simurail is not installed; deferred until registration completes.
     */
    public static void registerTrackType(TrackType trackType,
                                         Component displayName,
                                         Component shortName,
                                         boolean allowInverted,
                                         double width,
                                         double height,
                                         DoubleSupplier lateralMaxSpeedFactor,
                                         DoubleSupplier verticalMaxSpeedFactor,
                                         DoubleSupplier adhesionFactor,
                                         Supplier<BlockState> trackState) {
        if (!isLoaded()) {
            return;
        }
        Objects.requireNonNull(trackType, "trackType");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(shortName, "shortName");
        Objects.requireNonNull(lateralMaxSpeedFactor, "lateralMaxSpeedFactor");
        Objects.requireNonNull(verticalMaxSpeedFactor, "verticalMaxSpeedFactor");
        Objects.requireNonNull(adhesionFactor, "adhesionFactor");
        Objects.requireNonNull(trackState, "trackState");
        defer(() -> SimrailIntegration.registerTrackType(
                trackType, displayName, shortName, allowInverted, width, height,
                lateralMaxSpeedFactor, verticalMaxSpeedFactor, adhesionFactor, trackState
        ));
    }

    /**
     * Registers a track type entry with neutral speed/adhesion factors (1) and the material's
     * own block as the reference track state. No-ops without Simurail; deferred.
     */
    public static void registerTrackType(TrackType trackType,
                                         Component displayName,
                                         Component shortName,
                                         boolean allowInverted,
                                         double width,
                                         double height,
                                         TrackMaterial material) {
        if (!isLoaded()) {
            return;
        }
        Objects.requireNonNull(trackType, "trackType");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(shortName, "shortName");
        Objects.requireNonNull(material, "material");
        defer(() -> SimrailIntegration.registerTrackType(
                trackType, displayName, shortName, allowInverted, width, height,
                () -> 1, () -> 1, () -> 1, () -> material.getBlock().defaultBlockState()
        ));
    }

    /** Maps a track material to a simurail track type for physics resolution. No-ops without Simurail; deferred. */
    public static void registerTrackTypeOverride(TrackMaterial material, TrackType trackType) {
        if (!isLoaded()) {
            return;
        }
        Objects.requireNonNull(material, "material");
        Objects.requireNonNull(trackType, "trackType");
        defer(() -> SimrailIntegration.registerTrackTypeOverride(material, trackType));
    }

    /** Marks a track type as acceptable to every physics bogey regardless of its own valid types. */
    public static void registerUniversalTrackType(TrackType trackType) {
        if (!isLoaded()) {
            return;
        }
        Objects.requireNonNull(trackType, "trackType");
        defer(() -> SimrailIntegration.registerUniversalTrackType(trackType));
    }

    /**
     * Deferred bogey menu entry declaration: the entry id, optional display name, and the
     * Create style/size the entry selects. Loading this record never touches simurail classes.
     */
    public record BogeyMenuEntry(ResourceLocation id, Component displayName,
                                 BogeyStyle style, BogeySizes.BogeySize size) {

        /** Uses simurail's convention translation key {@code simurail_bogey_entry.<namespace>.<path>}. */
        public BogeyMenuEntry(ResourceLocation id, BogeyStyle style, BogeySizes.BogeySize size) {
            this(id, Component.translatable(Util.makeDescriptionId("simurail_bogey_entry", id)), style, size);
        }
    }
}

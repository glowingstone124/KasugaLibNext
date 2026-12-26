package test.lattice.create.track;

import com.simibubi.create.AllTags;
import com.simibubi.create.content.trains.track.TrackMaterial;
import cn.kycraft.lattice.create.compat.simrail.SimrailCompat;
import cn.kycraft.lattice.create.registration.track.TrackReg;
import cn.kycraft.lattice.registration.Registry;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import test.lattice.create.bogey.AllExampleBogey;

public final class ExampleTracks {
    public static final TrackReg<ExampleTrackBlock> STANDARD_TRACK = new TrackReg<>(
            "standard_track",
            ExampleTrackMaterial.STANDARD,
            (properties, material) -> new ExampleTrackBlock(properties, material, AllExampleBogey.STANDARD_BOGEY::getEntry)
    ).withBlockProperties(properties -> properties.strength(1.0f).noOcclusion());

    public static final TrackReg<ExampleTrackBlock> TIELESS_TRACK = new TrackReg<>(
            "tieless_track",
            ExampleTrackMaterial.TIELESS,
            (properties, material) -> new ExampleTrackBlock(properties, material, AllExampleBogey.CW2_BOGEY::getEntry)
    ).withBlockProperties(properties -> properties.strength(1.0f).noOcclusion());

    private static boolean registered;

    private ExampleTracks() {
    }

    public static synchronized void register(Registry registry) {
        if (registered) {
            return;
        }
        registered = true;

        // Simurail's track registries key by TrackType identity, so the instances handed to the
        // materials below are the same ones registered with SimrailCompat at the end.
        TrackMaterial.TrackType standardType = new TrackMaterial.TrackType(
                ResourceLocation.fromNamespaceAndPath(registry.getModId(), "standard"),
                (properties, material) -> new ExampleTrackBlock(
                        properties,
                        material,
                        AllExampleBogey.STANDARD_BOGEY::getEntry
                )
        );
        TrackMaterial.TrackType tielessType = new TrackMaterial.TrackType(
                ResourceLocation.fromNamespaceAndPath(registry.getModId(), "tieless"),
                (properties, material) -> new ExampleTrackBlock(
                        properties,
                        material,
                        AllExampleBogey.CW2_BOGEY::getEntry
                )
        );

        ExampleTrackMaterial.STANDARD
                .block(STANDARD_TRACK)
                .trackType(standardType)
                .setParent(registry);
        ExampleTrackMaterial.TIELESS
                .block(TIELESS_TRACK)
                .trackType(tielessType)
                .setParent(registry);
        STANDARD_TRACK.setParent(registry);
        TIELESS_TRACK.setParent(registry);

        // Simurail compat: teach the physics bogeys these track types. Deferred by SimrailCompat
        // until registration completes and a no-op when Simurail is absent. The track state
        // supplier resolves the registered block lazily, so registration order does not matter.
        SimrailCompat.registerTrackType(standardType,
                Component.literal("Standard Track"),
                Component.literal("Standard"),
                false, 15.45 * 2 / 16, 5.48125 / 16,
                () -> 1, () -> 1, () -> 1,
                () -> STANDARD_TRACK.getEntry().defaultBlockState());
        SimrailCompat.registerTrackType(tielessType,
                Component.literal("Tieless Track"),
                Component.literal("Tieless"),
                false, 15.45 * 2 / 16, 5.48125 / 16,
                () -> 1, () -> 1, () -> 1,
                () -> TIELESS_TRACK.getEntry().defaultBlockState());
    }
}

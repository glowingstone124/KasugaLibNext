package cn.kycraft.lattice.create.content.train.graph;

import cn.kycraft.lattice.create.CreateModBeans;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import jakarta.inject.Inject;
import jakarta.inject.Named;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.ModMismatchEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.apache.logging.log4j.Marker;
import org.apache.logging.log4j.MarkerManager;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Optional;

/** Owns the railway store and reports unsupported records during NeoForge world loading. */
@Context
@CreateModBeans
public class RailwayManager {
    static final String DATA_NAME = "lattice_railway_data";
    private static final Logger LOGGER = LogManager.getLogger();
    private static final Marker WORLD_PERSISTENCE = MarkerManager.getMarker("WP");

    @Inject @Named("modEventBus") IEventBus modBus;
    private Optional<RailwayLoadWarning> announced = Optional.empty();
    @Inject @Named("forgeEventBus") IEventBus gameBus;
    private RailwayData railwayData;

    static Path file(Path world) {
        return world.resolve("data").resolve(DATA_NAME + ".dat");
    }

    static RailwayData open(DimensionDataStorage storage, Path world) {
        // Vanilla invokes the same factory for missing files and for I/O failures before
        // the NBT reader runs. Only a confirmed absence permits a new, writable store.
        var data = storage.computeIfAbsent(new SavedData.Factory<>(() -> {
            Path file = file(world);
            if (!Files.notExists(file, LinkOption.NOFOLLOW_LINKS))
                throw new IllegalStateException("Cannot read existing railway file " + file);
            return new RailwayData();
        }, RailwayData::load), DATA_NAME);
        data.requireReadable();
        return data;
    }

    @PostConstruct
    void registerWorldCheck() {
        gameBus.addListener(this::serverStopped);
        if (FMLEnvironment.dist == Dist.DEDICATED_SERVER) modBus.addListener(this::checkWorld);
    }

    private void checkWorld(ModMismatchEvent event) {
        // This runs before a server exists. The event only supplies the locked level directory.
        var world = event.getLevelDirectory().path();
        announced = Optional.empty();
        try {
            announced = RailwayLoadWarning.inspect(world);
            announced.ifPresent(warning -> LOGGER.warn(WORLD_PERSISTENCE,
                    "World '{}' is missing railway extensions. Loading will skip {} records (ID=count) {}. Saving will discard them.",
                    event.getLevelDirectory().directoryName(), warning.count(), warning.unavailable()));
        } catch (IOException | RuntimeException failure) {
            LOGGER.warn(WORLD_PERSISTENCE, "Could not check railway data in {}", world, failure);
        }
    }

    private void serverStopped(ServerStoppedEvent event) {
        railwayData = null;
    }

    /**
     * Returns whether a graph callback without a level runs on the active server's tick thread.
     * Client graph packets also run in the integrated server JVM.
     */
    public static boolean isServerThread() {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
    }

    /**
     * Returns the server's overworld railway store for synchronous use on its tick thread.
     * @throws IllegalStateException outside that thread or before the store is loaded
     */
    public RailwayData getData() {
        if (!isServerThread()) throw new IllegalStateException("Railway data is owned by the server thread");
        if (railwayData == null) throw new IllegalStateException("Railway data has not loaded");
        return railwayData;
    }

    /**
     * Binds the active server's store and reports skipped records on its tick thread.
     * @throws IllegalStateException outside the active server thread or when the store cannot be safely read
     */
    public void load(MinecraftServer server) {
        if (server != ServerLifecycleHooks.getCurrentServer() || !isServerThread())
            throw new IllegalStateException("Only the active server thread can load railway data");
        railwayData = null;
        railwayData = open(server.overworld().getDataStorage(), server.getWorldPath(LevelResource.ROOT));
        var actual = railwayData.loadWarning();
        if (!actual.equals(announced)) {
            actual.ifPresent(warning -> LOGGER.warn(WORLD_PERSISTENCE,
                    "Skipped {} railway records (ID=count) {}. Failed decodes are retained. Missing extensions are discarded on save.",
                    warning.count(), warning.unavailable()));
        }
        announced = Optional.empty();
    }
}

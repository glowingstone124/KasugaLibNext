package cn.kycraft.lattice.core.saved;

import com.mojang.datafixers.DataFixer;
import jakarta.inject.Named;
import io.micronaut.context.annotation.Context;
import cn.kycraft.lattice.mixins.MinecraftServerAccess;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.nio.file.Path;
import java.util.HashMap;

/**
 * Manages a server-scoped cache of custom saved data keyed by Java class. Use from the
 * server lifecycle thread after startup. Loaded entries are saved on level saves and
 * server stopping and released when that server stops.
 */
@Context
public class CustomSavedDataManager {
    private MinecraftServer server;

    /**
     * Registers the manager on the NeoForge game event bus.
     * @param eventBus game event bus for level and server lifecycle events
     */
    public CustomSavedDataManager(@Named("forgeEventBus") IEventBus eventBus) {
        eventBus.addListener(EventPriority.HIGHEST, this::onServerStarting);
        eventBus.addListener(EventPriority.LOWEST,this::onLevelSaving);
        eventBus.addListener(EventPriority.HIGHEST, ServerStoppingEvent.class, event -> saveAll(event.getServer()));
        eventBus.addListener(EventPriority.LOWEST, this::onServerStopped);
    }

    private HashMap<Class<?>, CustomSavedData> savedData = new HashMap<>();

    /**
     * Sets the server used for subsequent saved-data lookups.
     * @param event event identifying the starting server
     */
    public void onServerStarting(ServerStartingEvent event) {
        this.server = event.getServer();
    }

    /**
     * Saves all loaded entries if the level belongs to the tracked server.
     * @param event level save event
     */
    public void onLevelSaving(LevelEvent.Save event) {
        MinecraftServer server = event.getLevel().getServer();
        saveAll(server);
    }

    private void saveAll(MinecraftServer server) {
        if (server == null || server != this.server) return;
        Path levelPath = getLevelPath(server);
        for (CustomSavedData savedDatum : this.savedData.values()) {
            savedDatum.save(levelPath, server.registryAccess());
        }
    }

    /**
     * Releases cached entries and the tracked server when that server stops.
     * @param event event identifying the stopped server
     */
    public void onServerStopped(ServerStoppedEvent event) {
        if (server != event.getServer()) return;
        savedData.clear();
        this.server = null;
    }

    /**
     * Returns the root directory for the server's save, shared by its dimensions.
     * @param server server whose storage is queried
     * @return save root directory
     */
    public Path getLevelPath(MinecraftServer server) {
        MinecraftServerAccess access = (MinecraftServerAccess) server;
        return access.getStorageSource().getLevelDirectory().path();
    }

    /**
     * Finds or loads one entry per class for the current server without supplying a data fixer.
     * @param <T> saved-data type
     * @param classType cache key and expected data type
     * @param factory loader used on a cache miss
     * @return cached or loaded data, or {@code null} when the loader returns {@code null}; null results are not cached
     */
    public <T extends CustomSavedData> T get(Class<T> classType, SimpleFactory<T> factory) {
        return get(classType, (path, provider, fixer) -> factory.create(path, provider));
    }

    /**
     * Finds or loads one entry per class for the current server. On a cache miss, the factory
     * receives the save root, registry access and server data fixer.
     * @param <T> saved-data type
     * @param classType cache key and expected data type
     * @param factory loader used on a cache miss
     * @return cached or loaded data, or {@code null} when the loader returns {@code null}; null results are not cached
     */
    public <T extends CustomSavedData> T get(Class<T> classType, Factory<T> factory) {
        if(this.savedData.containsKey(classType)){
            //noinspection unchecked
            return (T) this.savedData.get(classType);
        }
        Path levelPath = getLevelPath(this.server);
        T data = factory.create(levelPath, this.server.registryAccess(), this.server.getFixerUpper());
        if (data != null)
            this.savedData.put(classType, data);
        return data;
    }

    /**
     * Loads a saved-data entry with access to the server's data fixer.
     * @param <T> loaded data type
     */
    public interface Factory<T> {
        /**
         * Loads or creates the entry for a save.
         * @param path world save root directory
         * @param provider server registry lookup for data decoding
         * @param fixer server data fixer available for format migrations
         * @return entry to cache, or {@code null} to leave the class uncached
         */
        public T create(Path path, HolderLookup.Provider provider, DataFixer fixer);
    }

    /**
     * Loads a saved-data entry from the save path and registry lookup.
     * @param <T> loaded data type
     */
    public interface SimpleFactory<T> {
        /**
         * Loads or creates the entry for a save.
         * @param path world save root directory
         * @param provider server registry lookup for data decoding
         * @return entry to cache, or {@code null} to leave the class uncached
         */
        public T create(Path path, HolderLookup.Provider provider);
    }
}

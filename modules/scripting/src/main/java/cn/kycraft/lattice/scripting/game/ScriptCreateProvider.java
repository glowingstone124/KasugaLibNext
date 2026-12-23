package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scene.SceneHost;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.UUID;

/** Optional server-side bridge implemented by integrations such as the Create module. */
public interface ScriptCreateProvider {
    /**
     * Reads one train.
     *
     * @param server server
     * @param id train UUID
     * @return train snapshot
     */
    Map<String, Object> train(MinecraftServer server, UUID id);
    /**
     * Lists trains.
     *
     * @param server server
     * @param limit maximum count
     * @return train snapshots
     */
    Map<String, Object> trains(MinecraftServer server, int limit);
    /**
     * Sets target speed.
     *
     * @param server server
     * @param id train UUID
     * @param speed target speed
     * @return whether the request was accepted
     */
    boolean targetSpeed(MinecraftServer server, UUID id, double speed);
    /**
     * Cancels navigation.
     *
     * @param server server
     * @param id train UUID
     * @return whether navigation was cancelled
     */
    boolean cancelNavigation(MinecraftServer server, UUID id);
    /**
     * Lists stations in a network.
     *
     * @param server server
     * @param network network UUID
     * @param limit maximum count
     * @return station snapshots
     */
    List<Map<String, Object>> stations(MinecraftServer server, UUID network, int limit);
    /**
     * Routes a train to a station.
     *
     * @param server server
     * @param train train UUID
     * @param station station UUID
     * @param maxCost maximum route cost
     * @return route cost, or {@code null} when no route is available
     */
    Double navigate(MinecraftServer server, UUID train, UUID station, double maxCost);
    /**
     * Registers a train device type.
     *
     * @param id device type id
     * @param initialData initial data
     * @param interval update interval
     * @param events event sink
     */
    void registerTrainDevice(ResourceLocation id, String initialData, int interval,
                             BiConsumer<MinecraftServer, Map<String, Object>> events);
    /**
     * Gets a train device.
     *
     * @param server server
     * @param train train UUID
     * @param type device type
     * @return device data
     */
    String getTrainDevice(MinecraftServer server, UUID train, ResourceLocation type);
    /**
     * Sets a train device.
     *
     * @param server server
     * @param train train UUID
     * @param type device type
     * @param data device data
     * @return whether the device changed
     */
    boolean setTrainDevice(MinecraftServer server, UUID train, ResourceLocation type, String data);
    /**
     * Lists track networks.
     *
     * @param server server
     * @param limit maximum count
     * @return network snapshot
     */
    Map<String, Object> trackNetworks(MinecraftServer server, int limit);
    /**
     * Reads a track.
     *
     * @param level level
     * @param pos block position
     * @param direction optional direction
     * @return track snapshot, or {@code null} when absent
     */
    @Nullable Map<String, Object> track(ServerLevel level, BlockPos pos, @Nullable Vec3 direction);
    /**
     * Connects tracks.
     *
     * @param level level
     * @param from source position
     * @param to target position
     * @param player acting player
     * @param extend whether to extend
     * @return whether the tracks were connected
     */
    boolean connectTrack(ServerLevel level, BlockPos from, BlockPos to, ServerPlayer player, boolean extend);
    /**
     * Disconnects tracks.
     *
     * @param level level
     * @param from source position
     * @param to target position
     * @param drop whether to drop items
     * @return whether the tracks were disconnected
     */
    boolean disconnectTrack(ServerLevel level, BlockPos from, BlockPos to, boolean drop);
    /**
     * Reads a station.
     *
     * @param level level
     * @param pos block position
     * @return station snapshot, or {@code null} when absent
     */
    @Nullable Map<String, Object> station(ServerLevel level, BlockPos pos);
    /**
     * Renames a station.
     *
     * @param level level
     * @param pos block position
     * @param name new name
     * @return whether the station was renamed
     */
    boolean renameStation(ServerLevel level, BlockPos pos, String name);
    /**
     * Sets station assembly mode.
     *
     * @param level level
     * @param pos block position
     * @param enabled whether assembly mode is enabled
     * @param player acting player, or {@code null}
     * @return whether the mode changed
     */
    boolean stationAssemblyMode(ServerLevel level, BlockPos pos, boolean enabled, @Nullable ServerPlayer player);
    /**
     * Assembles a train.
     *
     * @param level level
     * @param pos station position
     * @param player acting player
     * @return train UUID, or {@code null} when assembly failed
     */
    @Nullable UUID assembleTrain(ServerLevel level, BlockPos pos, ServerPlayer player);
    /**
     * Disassembles a train.
     *
     * @param level level
     * @param pos station position
     * @param player acting player, or {@code null}
     * @return whether the train was disassembled
     */
    boolean disassembleTrain(ServerLevel level, BlockPos pos, @Nullable ServerPlayer player);
    /**
     * Returns the scene host for an entity.
     *
     * @param entity entity
     * @return scene host
     */
    SceneHost contraptionHost(Entity entity);
}

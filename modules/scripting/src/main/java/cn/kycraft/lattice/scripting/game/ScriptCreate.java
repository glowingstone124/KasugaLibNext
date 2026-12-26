package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import java.util.UUID;

/** Provides optional script integration with Create tracks, stations, and trains. */
public final class ScriptCreate implements ReusableScriptHandle {
    private record Address(UUID train, ResourceLocation type) {}
    private record BlockAddress(ResourceLocation dimension, BlockPos pos) {}
    private final ScriptGame game;
    private final GameHandles<Address, ScriptTrainDevice> devices = new GameHandles<>();
    private final GameHandles<BlockAddress, ScriptCreateTrack> tracks = new GameHandles<>();
    private final GameHandles<BlockAddress, ScriptCreateStation> stations = new GameHandles<>();

    ScriptCreate(ScriptGame game) { this.game = game; }

    /**
     * Tests whether the Create integration is available.
     *
     * @return whether the integration provider is installed
     */
    @Api public boolean available() {
        game.requireOwner();
        return game.runtime.createProvider() != null;
    }

    /**
     * Lists trains known to the Create integration.
     *
     * @param limit maximum result count
     * @param callback completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void trains(int limit, ScriptFunction callback) throws ScriptException {
        checkLimit(limit);
        game.call(callback, () -> provider().trains(game.runtime.server(), limit));
    }

    /**
     * Reads one train by UUID.
     *
     * @param id train UUID
     * @param callback completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void train(String id, ScriptFunction callback) throws ScriptException {
        UUID train = UUID.fromString(id);
        game.call(callback, () -> provider().train(game.runtime.server(), train));
    }

    /**
     * Sets a train's target speed.
     *
     * @param id train UUID
     * @param speed target speed
     * @param callback completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void targetSpeed(String id, Number speed, ScriptFunction callback) throws ScriptException {
        UUID train = UUID.fromString(id);
        double value = GameData.coordinate(speed);
        if (value < 0 || value > 1024) throw new IllegalArgumentException("Target speed is out of range");
        game.call(callback, () -> provider().targetSpeed(game.runtime.server(), train, value));
    }

    /**
     * Cancels train navigation.
     *
     * @param id train UUID
     * @param callback completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void cancelNavigation(String id, ScriptFunction callback) throws ScriptException {
        UUID train = UUID.fromString(id);
        game.call(callback, () -> provider().cancelNavigation(game.runtime.server(), train));
    }

    /**
     * Lists Create track networks.
     *
     * @param limit maximum result count
     * @param callback completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void trackNetworks(int limit, ScriptFunction callback) throws ScriptException {
        checkLimit(limit);
        game.call(callback, () -> provider().trackNetworks(game.runtime.server(), limit));
    }

    /**
     * Lists stations in a track network.
     *
     * @param network network UUID
     * @param limit maximum result count
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void stations(String network, int limit, ScriptFunction done) throws ScriptException {
        UUID graph = UUID.fromString(network);
        checkLimit(limit);
        game.call(done, () -> provider().stations(game.runtime.server(), graph, limit));
    }

    /**
     * Requests navigation for a train to a station.
     *
     * @param id train UUID
     * @param station station UUID
     * @param maxCost maximum route cost
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void navigate(String id, String station, Number maxCost, ScriptFunction done) throws ScriptException {
        UUID train = UUID.fromString(id);
        UUID destination = UUID.fromString(station);
        double cost = GameData.coordinate(maxCost);
        if (cost <= 0 || cost > 1_000_000) throw new IllegalArgumentException("Navigation cost must be in (0, 1000000]");
        game.call(done, () -> provider().navigate(game.runtime.server(), train, destination, cost));
    }

    /**
     * Returns a handle for a train device.
     *
     * @param train train UUID
     * @param type device type id
     * @return train device handle
     */
    @Api public ScriptTrainDevice device(String train, String type) {
        game.requireOwner();
        game.runtime.server();
        Address address = new Address(UUID.fromString(train), GameData.id(type));
        return devices.get(address, key -> new ScriptTrainDevice(game, key.train(), key.type()));
    }

    /**
     * Returns a track handle at a block position.
     *
     * @param dimension dimension resource id
     * @param x block X coordinate
     * @param y block Y coordinate
     * @param z block Z coordinate
     * @return track handle
     */
    @Api public ScriptCreateTrack trackAt(String dimension, int x, int y, int z) {
        game.requireOwner();
        game.runtime.server();
        BlockAddress address = new BlockAddress(GameData.id(dimension), new BlockPos(x, y, z));
        return tracks.get(address, key -> new ScriptCreateTrack(game, key.dimension(), key.pos()));
    }

    /**
     * Returns a station handle at a block position.
     *
     * @param dimension dimension resource id
     * @param x block X coordinate
     * @param y block Y coordinate
     * @param z block Z coordinate
     * @return station handle
     */
    @Api public ScriptCreateStation stationAt(String dimension, int x, int y, int z) {
        game.requireOwner();
        game.runtime.server();
        BlockAddress address = new BlockAddress(GameData.id(dimension), new BlockPos(x, y, z));
        return stations.get(address, key -> new ScriptCreateStation(game, key.dimension(), key.pos()));
    }

    ScriptCreateProvider provider() {
        ScriptCreateProvider bridge = game.runtime.createProvider();
        if (bridge == null) throw new IllegalStateException("Create integration is not loaded");
        return bridge;
    }

    private static void checkLimit(int limit) {
        if (limit < 1 || limit > 4096) throw new IllegalArgumentException("Create result limit must be 1–4096");
    }
}

package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

/** Script handle for a Create station block. */
public final class ScriptCreateStation implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation dimension;
    private final BlockPos pos;

    ScriptCreateStation(ScriptGame game, ResourceLocation dimension, BlockPos pos) {
        this.game = game;
        this.dimension = dimension;
        this.pos = pos;
    }

    /**
     * Returns the block handle for the station position.
     *
     * @return station block handle
     */
    @Api public ScriptBlock block() { return game.blocks().at(dimension.toString(), pos.getX(), pos.getY(), pos.getZ()); }

    /**
     * Reads station data.
     *
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> game.create().provider().station(level(), pos));
    }

    /**
     * Renames the station.
     *
     * @param name station name
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void rename(String name, ScriptFunction done) throws ScriptException {
        if (name.isBlank() || name.length() > 128) throw new IllegalArgumentException("Expected a station name of up to 128 characters");
        game.call(done, () -> game.create().provider().renameStation(level(), pos, name));
    }

    /**
     * Enables or disables assembly mode for the station.
     *
     * @param enabled whether assembly mode is enabled
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void assemblyMode(boolean enabled, ScriptFunction done) throws ScriptException {
        assemblyMode(enabled, "", done);
    }

    /**
     * Enables or disables assembly mode for a player.
     *
     * @param enabled whether assembly mode is enabled
     * @param player player UUID, or an empty string for no player
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void assemblyMode(boolean enabled, String player, ScriptFunction done) throws ScriptException {
        UUID actor = player.isEmpty() ? null : UUID.fromString(player);
        game.call(done, () -> {
            ServerLevel level = level();
            return game.create().provider().stationAssemblyMode(level, pos, enabled, player(level, actor));
        });
    }

    /**
     * Assembles a train at the station.
     *
     * @param player player UUID
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void assemble(String player, ScriptFunction done) throws ScriptException {
        UUID actor = UUID.fromString(player);
        game.call(done, () -> {
            ServerLevel level = level();
            UUID result = game.create().provider().assembleTrain(level, pos, player(level, actor));
            return result == null ? null : result.toString();
        });
    }

    /**
     * Disassembles a train without a specific player.
     *
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void disassemble(ScriptFunction done) throws ScriptException { disassemble("", done); }

    /**
     * Disassembles a train at the station.
     *
     * @param player player UUID, or an empty string for no player
     * @param done completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void disassemble(String player, ScriptFunction done) throws ScriptException {
        UUID actor = player.isEmpty() ? null : UUID.fromString(player);
        game.call(done, () -> {
            ServerLevel level = level();
            return game.create().provider().disassembleTrain(level, pos, player(level, actor));
        });
    }

    private ServerLevel level() {
        ServerLevel level = game.runtime.level(dimension);
        ScriptGameRuntime.requireLoaded(level, pos);
        return level;
    }

    private @Nullable ServerPlayer player(ServerLevel level, @Nullable UUID actor) {
        if (actor == null) return null;
        ServerPlayer player = game.runtime.player(actor);
        if (player.level() != level) throw new IllegalArgumentException("The player must be in the station dimension");
        return player;
    }
}

package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;

/** Provides script access to block lookup, registration, and world-block operations. */
public final class ScriptBlocks implements ReusableScriptHandle {
    private record Address(ResourceLocation dimension, BlockPos position) {}

    private final ScriptGame game;
    private final GameHandles<Address, ScriptBlock> handles = new GameHandles<>();

    ScriptBlocks(ScriptGame game) { this.game = game; }

    /**
     * Returns a reusable block handle.
     *
     * @param dimension dimension resource id
     * @param x block X coordinate
     * @param y block Y coordinate
     * @param z block Z coordinate
     * @return block handle
     */
    @Api
    public ScriptBlock at(String dimension, int x, int y, int z) {
        game.requireOwner();
        game.runtime.server();
        return atFromHost(GameData.id(dimension), new BlockPos(x, y, z));
    }

    ScriptBlock atFromHost(ResourceLocation dimension, BlockPos position) {
        return handles.get(new Address(dimension, position.immutable()),
                address -> new ScriptBlock(game, address.dimension(), address.position()));
    }

    /**
     * Registers a block event callback.
     *
     * @param id block id filter
     * @param event event name
     * @param callback callback function
     * @return subscription id
     * @throws ScriptException if the callback cannot be registered
     */
    @Api
    public int on(String id, String event, ScriptFunction callback) throws ScriptException {
        return game.events().on("block." + event, id, callback);
    }

    /**
     * Registers an intercepting block event callback.
     *
     * @param id block id filter
     * @param event event name
     * @param callback callback function
     * @return subscription id
     * @throws ScriptException if the callback cannot be registered
     */
    @Api
    public int intercept(String id, String event, ScriptFunction callback) throws ScriptException {
        return game.events().intercept("block." + event, id, callback);
    }

    /**
     * Registers a block behavior hook.
     *
     * @param id block id filter
     * @param hook behavior hook name
     * @param callback callback function
     * @return behavior id
     * @throws ScriptException if the callback cannot be registered
     */
    @Api
    public int behavior(String id, String hook, ScriptFunction callback) throws ScriptException {
        return game.behavior(ScriptContentKind.BLOCK, id, hook, callback);
    }
}

package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

/** Controls one client-side render effect owned by a script package. */
public final class ScriptRenderEffect implements ReusableScriptHandle, ScriptHostResources.Resource {
    /** Client implementation of a script render effect. */
    public interface Effect {
        /**
         * Returns whether the effect is closed.
         *
         * @return whether the effect is closed
         */
        boolean isClosed();
        /**
         * Returns a snapshot of effect state.
         *
         * @return the effect state snapshot
         */
        Map<String, Object> snapshot();
        /**
         * Moves the effect to a position.
         *
         * @param position the destination position
         */
        void move(Vec3 position);
        /** Closes the effect. */
        void close();
    }

    private final ScriptGame game;
    private final Effect effect;

    ScriptRenderEffect(ScriptGame game, Effect effect) {
        this.game = game;
        this.effect = effect;
    }

    /**
     * Reports the effect snapshot.
     *
     * @param callback the callback receiving effect state
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction callback) throws ScriptException { game.call(callback, effect::snapshot); }

    /**
     * Moves the effect to a world position.
     *
     * @param x destination X coordinate
     * @param y destination Y coordinate
     * @param z destination Z coordinate
     * @param callback the callback receiving whether the move was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void move(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 position = GameData.vector(x, y, z);
        game.call(callback, () -> {
            if (isClosed()) return false;
            effect.move(position);
            return true;
        });
    }

    /**
     * Closes the effect.
     *
     * @param callback the callback receiving whether the effect was closed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() { return effect.isClosed(); }
    @Override public void close() { effect.close(); }
}

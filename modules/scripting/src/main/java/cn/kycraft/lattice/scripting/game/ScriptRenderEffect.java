package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

/** Script-owned handle for a client rendering effect such as a billboard or black hole. */
public final class ScriptRenderEffect implements ReusableScriptHandle, ScriptHostResources.Resource {
    /** Host-side operations used by a script rendering effect handle. */
    public interface Effect {
        /**
         * Checks whether the effect has ended or been removed.
         *
         * @return whether the effect is closed
         */
        boolean isClosed();
        /**
         * Reads the effect's current script-visible state.
         *
         * @return a property map whose keys depend on the kind of effect
         */
        Map<String, Object> snapshot();
        /**
         * Sets the effect's position while it is active.
         *
         * @param position world position in blocks
         */
        void move(Vec3 position);
        /** Removes the effect from rendering and releases its host registration. */
        void close();
    }

    private final ScriptGame game;
    private final Effect effect;

    ScriptRenderEffect(ScriptGame game, Effect effect) {
        this.game = game;
        this.effect = effect;
    }

    /**
     * Reads the current effect state on the host.
     *
     * @param callback completion receiving the state map or an error
     * @throws ScriptException if the callback cannot be retained
     */
    @Api public void get(ScriptFunction callback) throws ScriptException { game.call(callback, effect::snapshot); }

    /**
     * Requests a change of the effect's world position.
     *
     * @param x world X coordinate in blocks
     * @param y world Y coordinate in blocks
     * @param z world Z coordinate in blocks
     * @param callback completion receiving true if the move was applied, false if the effect was
     *                 closed when the host handled the request, or an error
     * @throws IllegalArgumentException if a coordinate is invalid
     * @throws ScriptException if the callback cannot be retained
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
     * Requests removal of the effect on the host.
     *
     * @param callback completion receiving true if removed, false if already closed, or an error
     * @throws ScriptException if the callback cannot be retained
     */
    @Api public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    /**
     * Checks the host effect's lifetime.
     *
     * @return whether the effect is closed
     */
    @Override public boolean isClosed() { return effect.isClosed(); }
    /** Removes the host effect directly; scripts use the scheduled {@link #remove} operation. */
    @Override public void close() { effect.close(); }
}

package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.game.client.ScriptSceneClient;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** Creates script-owned scenes and manages their scene-node access. */
public final class ScriptScenes implements ReusableScriptHandle {
    private final ScriptGame game;

    ScriptScenes(ScriptGame game) { this.game = game; }

    /**
     * Opens a client scene at a fixed world position.
     *
     * @param x world X coordinate in blocks
     * @param y world Y coordinate in blocks
     * @param z world Z coordinate in blocks
     * @param callback completion receiving the scene node or an error
     * @throws ScriptException if the callback cannot be retained for later delivery
     */
    @Api
    public void open(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 position = GameData.vector(x, y, z);
        game.call(callback, () -> {
            game.runtime.requireClient();
            return ScriptSceneNode.own(game, ScriptSceneClient.open(position));
        });
    }

    /**
     * Attaches a client scene to an entity's interpolated position and yaw.
     *
     * @param entity UUID of an entity in the current client level
     * @param x host-local X offset in blocks
     * @param y host-local Y offset in blocks
     * @param z host-local Z offset in blocks
     * @param callback completion receiving the scene node or an error
     * @throws IllegalArgumentException if the UUID or coordinates are invalid
     * @throws ScriptException if the callback cannot be retained for later delivery
     */
    @Api
    public void followEntity(String entity, Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        UUID id = UUID.fromString(entity);
        Vec3 offset = GameData.vector(x, y, z);
        game.call(callback, () -> {
            game.runtime.requireClient();
            return ScriptSceneNode.own(game, ScriptSceneClient.followEntity(id, offset));
        });
    }

    /**
     * Attaches a client scene to the contraption pose supplied by the Create integration.
     *
     * @param entity UUID of the contraption entity in the current client level
     * @param x host-local X offset in blocks
     * @param y host-local Y offset in blocks
     * @param z host-local Z offset in blocks
     * @param done completion receiving the scene node or an error
     * @throws IllegalArgumentException if the UUID or coordinates are invalid
     * @throws ScriptException if the callback cannot be retained for later delivery
     */
    @Api
    public void followContraption(String entity, Number x, Number y, Number z, ScriptFunction done) throws ScriptException {
        UUID id = UUID.fromString(entity);
        Vec3 offset = GameData.vector(x, y, z);
        game.call(done, () -> {
            game.runtime.requireClient();
            return ScriptSceneNode.own(game, ScriptSceneClient.followContraption(id, offset, game.create().provider()));
        });
    }

    /**
     * Attaches a client scene to a live rigid body owned by this script game.
     *
     * @param body rigid body to follow
     * @param x host-local X offset in blocks
     * @param y host-local Y offset in blocks
     * @param z host-local Z offset in blocks
     * @param callback completion receiving the scene node or an error
     * @throws IllegalArgumentException if the body belongs to another package or the coordinates are invalid
     * @throws ScriptException if the callback cannot be retained for later delivery
     */
    @Api
    public void followBody(ScriptRigidBody body, Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 offset = GameData.vector(x, y, z);
        if (body.owner.game != game) throw new IllegalArgumentException("Rigid body belongs to another package");
        game.call(callback, () -> {
            game.runtime.requireClient();
            return ScriptSceneNode.own(game, ScriptSceneClient.followBody(body, offset));
        });
    }
}

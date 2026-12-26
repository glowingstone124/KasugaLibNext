package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.RigidBodyWorld;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import org.joml.Vector3f;

import java.util.Map;

/** A kinematic capsule with script-controlled displacement. */
public final class ScriptPhysicsCharacter implements ReusableScriptHandle {
    private final ScriptPhysicsWorld owner;
    private final Vector3f feet;
    private final float radius;
    private final float height;
    private final float floorNormalY;
    private boolean grounded;

    ScriptPhysicsCharacter(ScriptPhysicsWorld owner, Vector3f feet, float radius, float height, float floorNormalY) {
        this.owner = owner;
        this.feet = feet;
        this.radius = radius;
        this.height = height;
        this.floorNormalY = floorNormalY;
    }

    /**
     * Reports the character position and grounded state.
     *
     * @param callback the callback receiving the character snapshot
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction callback) throws ScriptException {
        owner.game.call(callback, () -> {
            requireOpen();
            return Map.of("position", ScriptPhysicsWorld.snapshot(feet), "grounded", grounded);
        });
    }

    /**
     * Moves the character through the physics world.
     *
     * @param x requested displacement along X
     * @param y requested displacement along Y
     * @param z requested displacement along Z
     * @param callback the callback receiving the resulting motion
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void move(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vector3f displacement = ScriptPhysicsWorld.vector(x, y, z);
        if (displacement.lengthSquared() > 64) throw new IllegalArgumentException("Character displacement exceeds eight blocks");
        owner.game.call(callback, () -> {
            requireOpen();
            ScriptPhysicsWorld.checkCoordinates((double) feet.x + displacement.x, (double) feet.y + displacement.y,
                    (double) feet.z + displacement.z);
            RigidBodyWorld.CharacterMotion motion = owner.world.moveCharacter(feet, radius, height, floorNormalY, displacement);
            ScriptPhysicsWorld.checkCoordinates(motion.feet().x, motion.feet().y, motion.feet().z);
            Vector3f moved = new Vector3f(motion.feet()).sub(feet);
            feet.set(motion.feet());
            grounded = motion.grounded();
            return Map.of("position", ScriptPhysicsWorld.snapshot(feet), "moved", ScriptPhysicsWorld.snapshot(moved),
                    "grounded", grounded);
        });
    }

    /**
     * Teleports the character to a position.
     *
     * @param x destination X coordinate
     * @param y destination Y coordinate
     * @param z destination Z coordinate
     * @param callback the callback receiving whether the teleport was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void teleport(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vector3f next = ScriptPhysicsWorld.vector(x, y, z);
        owner.game.call(callback, () -> {
            requireOpen();
            feet.set(next);
            grounded = false;
            return true;
        });
    }

    /**
     * Removes the character from its physics world.
     *
     * @param callback the callback receiving whether the character was removed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void remove(ScriptFunction callback) throws ScriptException {
        owner.game.call(callback, () -> owner.remove(this));
    }

    private void requireOpen() {
        if (!owner.has(this)) throw new IllegalStateException("Physics character is closed");
    }
}

package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.rendering.models.mc.dynamic.physics.MinecraftBlockRagdollEnvironment;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.DistanceJoint;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.GenericRigidBody;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.RigidBodyWorld;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.SimBody;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.joml.Vector3f;
import org.joml.Vector3fc;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/** Owns a script-visible rigid-body simulation bound to one Minecraft level. */
public final class ScriptPhysicsWorld implements ReusableScriptHandle, ScriptHostResources.Resource {
    final ScriptGame game;
    final Level level;
    final RigidBodyWorld world;
    final Map<SimBody, ScriptRigidBody> bodies = new IdentityHashMap<>();
    private final Set<ScriptPhysicsCharacter> characters = new HashSet<>();
    private final Supplier<Level> currentLevel;
    private int colliders;
    private boolean closed;

    ScriptPhysicsWorld(ScriptGame game, Level level, Supplier<Level> currentLevel, float hertz, int substeps, boolean terrain) {
        this.game = game;
        this.level = level;
        this.currentLevel = currentLevel;
        world = new RigidBodyWorld(List.of(), List.of(), substeps);
        try {
            world.setSimulationHertz(hertz);
            if (terrain) world.setCollisionEnvironment(new MinecraftBlockRagdollEnvironment(() -> level, 5));
        } catch (RuntimeException failure) {
            world.close();
            throw failure;
        }
    }

    /**
     * Returns the dimension containing this simulation.
     *
     * @return the dimension resource location
     */
    @Api public String dimension() { return level.dimension().location().toString(); }

    /**
     * Creates a rigid body from a shape definition.
     *
     * @param definition the rigid-body definition
     * @param callback the callback receiving the body handle
     * @throws ScriptException if the definition or callback is invalid
     */
    @Api
    public void body(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        float mass = options.number("mass", 1, 0.001F, 100_000);
        Shape shape = switch (options.string("shape", "box")) {
            case "sphere" -> new Shape("sphere", options.number("radius", .5F, .001F, 128), 0, 0);
            case "box" -> new Shape("box", options.number("halfX", .5F, .001F, 128),
                    options.number("halfY", .5F, .001F, 128), options.number("halfZ", .5F, .001F, 128));
            case "capsule" -> new Shape("capsule", options.number("radius", .25F, .001F, 128),
                    options.number("height", 1, .001F, 256), 0);
            default -> throw new IllegalArgumentException("Unknown rigid body shape");
        };
        Vector3f position = new Vector3f(options.number("x", 0, -30_000_000, 30_000_000),
                options.number("y", 0, -30_000_000, 30_000_000), options.number("z", 0, -30_000_000, 30_000_000));
        float friction = options.number("friction", .6F, 0, 4);
        float restitution = options.number("restitution", 0, 0, 1);
        options.finish();
        game.call(callback, () -> {
            requireOpen();
            if (bodies.size() >= 128) throw new IllegalStateException("Physics world already owns 128 bodies");
            GenericRigidBody body = shape.create(mass).at(position).friction(friction).restitution(restitution);
            body.wireWake(world::wake);
            if (!world.add(body)) throw new IllegalStateException("Could not add rigid body");
            ScriptRigidBody handle = new ScriptRigidBody(this, body);
            bodies.put(body, handle);
            return handle;
        });
    }

    /**
     * Adds a static ground plane.
     *
     * @param y the ground Y coordinate
     * @param callback the callback receiving whether the collider was added
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void ground(Number y, ScriptFunction callback) throws ScriptException {
        float height = (float) GameData.coordinate(y);
        game.call(callback, () -> {
            requireOpen();
            if (colliders >= 256) throw new IllegalStateException("Too many static colliders");
            world.addGroundPlane(height, .6F, 0);
            colliders++;
            return true;
        });
    }

    /**
     * Creates a kinematic character capsule.
     *
     * @param definition the character definition
     * @param callback the callback receiving the character handle
     * @throws ScriptException if the definition or callback is invalid
     */
    @Api
    public void character(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        Vector3f feet = new Vector3f(options.number("x", 0, -30_000_000, 30_000_000),
                options.number("y", 0, -30_000_000, 30_000_000), options.number("z", 0, -30_000_000, 30_000_000));
        float radius = options.number("radius", .35F, .05F, 2);
        float height = options.number("height", 1.8F, .1F, 8);
        if (height < radius * 2) throw new IllegalArgumentException("Character height must be at least twice its radius");
        float floorNormalY = (float) Math.cos(Math.toRadians(options.number("groundAngle", 50, 0, 80)));
        options.finish();
        game.call(callback, () -> {
            requireOpen();
            if (characters.size() >= 32) throw new IllegalStateException("Physics world already owns 32 characters");
            ScriptPhysicsCharacter character = new ScriptPhysicsCharacter(this, feet, radius, height, floorNormalY);
            characters.add(character);
            return character;
        });
    }

    boolean has(ScriptPhysicsCharacter character) { return !isClosed() && characters.contains(character); }
    boolean remove(ScriptPhysicsCharacter character) { return !isClosed() && characters.remove(character); }

    /**
     * Advances the simulation by a duration in seconds.
     *
     * @param delta simulation duration in seconds
     * @param callback the callback receiving the fixed-step count
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void step(Number delta, ScriptFunction callback) throws ScriptException {
        float seconds = positive(delta, .1F, "Step duration");
        game.call(callback, () -> {
            requireOpen();
            world.step(seconds, RigidBodyWorld.KinematicDriver.none());
            for (ScriptRigidBody body : bodies.values()) body.updateDrivenEntity();
            return world.lastFixedStepCount();
        });
    }

    /**
     * Sets the world gravity vector.
     *
     * @param x gravity X component
     * @param y gravity Y component
     * @param z gravity Z component
     * @param callback the callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void gravity(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vector3f gravity = vector(x, y, z);
        game.call(callback, () -> {
            requireOpen();
            world.setGravity(gravity);
            return true;
        });
    }

    /**
     * Raycasts through the physics world.
     *
     * @param x ray origin X
     * @param y ray origin Y
     * @param z ray origin Z
     * @param dx ray direction X
     * @param dy ray direction Y
     * @param dz ray direction Z
     * @param distance maximum ray distance
     * @param callback the callback receiving the hit snapshot or {@code null}
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void raycast(Number x, Number y, Number z, Number dx, Number dy, Number dz, Number distance,
                        ScriptFunction callback) throws ScriptException {
        Vector3f origin = vector(x, y, z);
        Vector3f direction = vector(dx, dy, dz);
        if (direction.lengthSquared() < 0.000001F) throw new IllegalArgumentException("Ray direction is zero");
        float length = positive(distance, 4096, "Ray distance");
        game.call(callback, () -> {
            requireOpen();
            return world.raycast(origin, direction, length).map(hit -> {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("position", snapshot(hit.point()));
                result.put("distance", hit.distance());
                result.put("body", bodies.get(hit.body()));
                return result;
            }).orElse(null);
        });
    }

    /**
     * Adds a distance joint between two bodies.
     *
     * @param a the first body
     * @param b the second body
     * @param length the rest length
     * @param callback the callback receiving the joint handle
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void distanceJoint(ScriptRigidBody a, ScriptRigidBody b, Number length, ScriptFunction callback) throws ScriptException {
        float rest = positive(length, 1024, "Joint length");
        game.call(callback, () -> {
            requireOpen();
            if (a == b || a.owner != this || b.owner != this || !bodies.containsKey(a.body) || !bodies.containsKey(b.body)) {
                throw new IllegalArgumentException("Expected two distinct live bodies in this simulation");
            }
            if (world.physicsJoints().size() >= 256) throw new IllegalStateException("Too many joints");
            DistanceJoint joint = DistanceJoint.between(a.body, b.body).length(rest).build();
            world.add(joint);
            return new ScriptDistanceJoint(this, joint);
        });
    }

    /**
     * Closes the physics world and releases its bodies and joints.
     *
     * @param callback the callback receiving whether the world was closed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    void requireOpen() {
        if (isClosed()) throw new IllegalStateException("Physics simulation is closed");
    }

    @Override public boolean isClosed() {
        if (!closed) {
            Level loaded = null;
            try { loaded = currentLevel.get(); }
            catch (IllegalArgumentException | IllegalStateException absent) { /* world unloaded */ }
            if (loaded != level) close();
        }
        return closed;
    }

    @Override public boolean isIn(ServerLevel level) { return this.level == level; }

    @Override public void close() {
        if (closed) return;
        closed = true;
        try { world.close(); }
        finally {
            for (ScriptRigidBody body : bodies.values()) body.releaseEntity();
            bodies.clear();
            characters.clear();
        }
    }

    static Vector3f vector(Number x, Number y, Number z) {
        double px = x.doubleValue(), py = y.doubleValue(), pz = z.doubleValue();
        checkCoordinates(px, py, pz);
        return new Vector3f((float) px, (float) py, (float) pz);
    }

    static void checkCoordinates(double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || Math.abs(x) > 30_000_000
                || Math.abs(y) > 30_000_000 || Math.abs(z) > 30_000_000) {
            throw new IllegalArgumentException("Physics vector is outside coordinate limits");
        }
    }

    static float positive(Number value, float max, String name) {
        float number = value.floatValue();
        if (!Float.isFinite(number) || number <= 0 || number > max) throw new IllegalArgumentException("Invalid " + name);
        return number;
    }

    static List<Float> snapshot(Vector3fc vector) { return List.of(vector.x(), vector.y(), vector.z()); }

    private record Shape(String type, float x, float y, float z) {
        GenericRigidBody create(float mass) {
            return switch (type) {
                case "sphere" -> GenericRigidBody.sphere(x, mass);
                case "box" -> GenericRigidBody.box(new Vector3f(x, y, z), mass);
                case "capsule" -> GenericRigidBody.capsule(x, y, mass);
                default -> throw new IllegalStateException("Invalid rigid body shape");
            };
        }
    }
}

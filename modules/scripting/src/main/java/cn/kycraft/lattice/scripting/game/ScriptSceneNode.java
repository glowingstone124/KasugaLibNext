package cn.kycraft.lattice.scripting.game;

import com.mojang.serialization.JsonOps;
import cn.kycraft.lattice.rendering.lighting.LightColor;
import cn.kycraft.lattice.rendering.lighting.LightSource;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelInstance;
import cn.kycraft.lattice.rendering.models.uml.dynamic.ModelPosing;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.Pose;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.PoseDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.fsm.codec.TransformDefinition;
import cn.kycraft.lattice.rendering.weather.WeatherFilterVolume;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** A script handle for a node in a client-side world scene. */
public final class ScriptSceneNode implements ReusableScriptHandle, ScriptHostResources.Resource {
    /** Operations exposed by the client-side scene implementation. */
    public interface View {
        /**
         * Returns whether the node has been closed.
         *
         * @return whether the node is closed
         */
        boolean isClosed();

        /**
         * Resolves a local offset to a world position.
         *
         * @param offset the local offset
         * @return the world position, or {@code null} when the scene host is unavailable
         */
        @Nullable Vec3 worldPosition(Vec3 offset);

        /**
         * Returns a serializable node snapshot.
         *
         * @return the node snapshot
         */
        Map<String, Object> snapshot();

        /**
         * Sets the node transform.
         *
         * @param matrix the node transform
         */
        void transform(Matrix4f matrix);

        /**
         * Sets node visibility.
         *
         * @param visible whether the node should be visible
         */
        void visible(boolean visible);

        /**
         * Adds a child group.
         *
         * @return the child group
         */
        View group();

        /**
         * Adds a model child.
         *
         * @param id the model resource identifier
         * @param member the optional model member name
         * @return the model child
         */
        View model(ResourceLocation id, @Nullable String member);

        /**
         * Adds a structure child.
         *
         * @param id the structure resource identifier
         * @return the structure child
         */
        View structure(ResourceLocation id);

        /**
         * Adds a captured block-region child.
         *
         * @param min the minimum block position
         * @param max the maximum block position
         * @return the captured structure child
         */
        View capture(BlockPos min, BlockPos max);

        /**
         * Adds a world light child.
         *
         * @param settings the light settings
         * @return the light child
         */
        View light(LightSource settings);

        /**
         * Updates a world light child.
         *
         * @param settings the light settings
         */
        void lightSettings(LightSource settings);

        /**
         * Adds a weather filter child.
         *
         * @param volume the weather filter volume
         * @return the weather filter child
         */
        View weatherFilter(WeatherFilterVolume volume);

        /**
         * Updates a weather filter child.
         *
         * @param volume the weather filter volume
         */
        void weatherSettings(WeatherFilterVolume volume);

        /**
         * Picks a block in the node's model.
         *
         * @param from the ray start in world coordinates
         * @param to the ray end in world coordinates
         * @return the hit snapshot, or {@code null} when nothing was hit
         */
        @Nullable Map<String, Object> pick(Vec3 from, Vec3 to);

        /**
         * Returns the model instance attached to this node.
         *
         * @return the model instance
         */
        ModelInstance modelInstance();

        /**
         * Configures model layer display.
         *
         * @param axis the layer axis
         * @param first the first layer index
         * @param last the last layer index
         * @param separation the distance between layers
         * @param panel whether to add an automatic panel
         */
        void layers(String axis, int first, int last, float separation, boolean panel);

        /** Closes the node and releases its scene resources. */
        void close();
    }

    private final ScriptGame game;
    private final View view;

    private ScriptSceneNode(ScriptGame game, View view) {
        this.game = game;
        this.view = view;
    }

    static ScriptSceneNode own(ScriptGame game, View view) {
        ScriptSceneNode node = new ScriptSceneNode(game, view);
        game.hostResources.add(node);
        return node;
    }

    /**
     * Reports the node state snapshot.
     *
     * @param callback callback receiving the snapshot
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction callback) throws ScriptException { game.call(callback, view::snapshot); }

    /**
     * Reports the node origin in world coordinates.
     *
     * @param callback callback receiving the position or {@code null}
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void worldPosition(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Vec3 position = view.worldPosition(Vec3.ZERO);
            return position == null ? null : java.util.List.of(position.x, position.y, position.z);
        });
    }

    @Nullable Vec3 worldPosition(Vec3 offset) { return view.worldPosition(offset); }
    boolean belongsTo(ScriptGame owner) { return game == owner; }

    /**
     * Updates the node transform from a script definition.
     *
     * @param definition transform fields such as position, rotation and scale
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the definition or callback cannot be processed
     */
    @Api
    public void transform(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        float x = options.number("x", 0, -30_000_000, 30_000_000);
        float y = options.number("y", 0, -30_000_000, 30_000_000);
        float z = options.number("z", 0, -30_000_000, 30_000_000);
        float rx = options.number("rotateX", 0, -360, 360);
        float ry = options.number("rotateY", 0, -360, 360);
        float rz = options.number("rotateZ", 0, -360, 360);
        float scale = options.number("scale", 1, 0.0001F, 1024);
        options.finish();
        Matrix4f matrix = new Matrix4f().translation(x, y, z)
                .rotateXYZ((float) Math.toRadians(rx), (float) Math.toRadians(ry), (float) Math.toRadians(rz)).scale(scale);
        change(callback, () -> view.transform(matrix));
    }

    /**
     * Sets node visibility.
     *
     * @param visible whether the node should be visible
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void visible(boolean visible, ScriptFunction callback) throws ScriptException {
        change(callback, () -> view.visible(visible));
    }

    /**
     * Adds a child group.
     *
     * @param callback callback receiving the child node
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void group(ScriptFunction callback) throws ScriptException {
        add(callback, view::group);
    }

    /**
     * Adds a model child.
     *
     * @param resource the model resource identifier
     * @param member the optional model member name
     * @param callback callback receiving the child node
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void model(String resource, String member, ScriptFunction callback) throws ScriptException {
        ResourceLocation id = GameData.id(resource);
        if (member.length() > 256) throw new IllegalArgumentException("Model member name is too long");
        add(callback, () -> view.model(id, member.isEmpty() ? null : member));
    }

    /**
     * Adds a structure child.
     *
     * @param resource the structure resource identifier
     * @param callback callback receiving the child node
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void structure(String resource, ScriptFunction callback) throws ScriptException {
        ResourceLocation id = GameData.id(resource);
        add(callback, () -> view.structure(id));
    }

    /**
     * Adds a captured block-region child.
     *
     * @param x the minimum x coordinate
     * @param y the minimum y coordinate
     * @param z the minimum z coordinate
     * @param endX the maximum x coordinate
     * @param endY the maximum y coordinate
     * @param endZ the maximum z coordinate
     * @param callback callback receiving the child node
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void capture(int x, int y, int z, int endX, int endY, int endZ, ScriptFunction callback)
            throws ScriptException {
        BlockPos min = new BlockPos(x, y, z);
        BlockPos max = new BlockPos(endX, endY, endZ);
        add(callback, () -> view.capture(min, max));
    }

    /**
     * Adds a world light child.
     *
     * @param definition light settings
     * @param callback callback receiving the child node
     * @throws ScriptException if the definition or callback cannot be processed
     */
    @Api
    public void light(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        LightSource settings = lightSource(definition);
        add(callback, () -> view.light(settings));
    }

    /**
     * Updates a world light child.
     *
     * @param definition light settings
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the definition or callback cannot be processed
     */
    @Api
    public void lightSettings(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        LightSource settings = lightSource(definition);
        change(callback, () -> view.lightSettings(settings));
    }

    /**
     * Adds a weather filter child.
     *
     * @param definition weather filter settings
     * @param callback callback receiving the child node
     * @throws ScriptException if the definition or callback cannot be processed
     */
    @Api public void weatherFilter(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        WeatherFilterVolume volume = weatherVolume(definition);
        add(callback, () -> view.weatherFilter(volume));
    }

    /**
     * Updates a weather filter child.
     *
     * @param definition weather filter settings
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the definition or callback cannot be processed
     */
    @Api public void weatherSettings(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        WeatherFilterVolume volume = weatherVolume(definition);
        change(callback, () -> view.weatherSettings(volume));
    }

    /**
     * Picks the first block intersected by a scene ray.
     *
     * @param x the ray start x coordinate
     * @param y the ray start y coordinate
     * @param z the ray start z coordinate
     * @param endX the ray end x coordinate
     * @param endY the ray end y coordinate
     * @param endZ the ray end z coordinate
     * @param callback callback receiving the hit snapshot or {@code null}
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void pick(Number x, Number y, Number z, Number endX, Number endY, Number endZ, ScriptFunction callback)
            throws ScriptException {
        Vec3 from = GameData.vector(x, y, z);
        Vec3 to = GameData.vector(endX, endY, endZ);
        if (from.distanceToSqr(to) > 512 * 512) throw new IllegalArgumentException("Scene pick ray exceeds 512 blocks");
        game.call(callback, () -> {
            requireOpen();
            return view.pick(from, to);
        });
    }

    private static WeatherFilterVolume weatherVolume(ScriptValue definition) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        WeatherFilterVolume volume = WeatherFilterVolume.box(options.number("sizeX", 1, 0.001f, 256),
                        options.number("sizeY", 1, 0.001f, 256), options.number("sizeZ", 1, 0.001f, 256))
                .position(options.number("x", 0, -1024, 1024), options.number("y", 0, -1024, 1024),
                        options.number("z", 0, -1024, 1024))
                .rotation(options.number("yaw", 0, -360, 360), options.number("pitch", 0, -360, 360),
                        options.number("roll", 0, -360, 360))
                .strength(options.number("strength", 1, 0, 1)).feather(options.number("feather", 0, 0, 0.49f)).build();
        options.finish();
        return volume;
    }

    /**
     * Sets visibility for a model bone.
     *
     * @param bone the bone name
     * @param visible whether the bone should be visible
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void boneVisible(String bone, boolean visible, ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            return view.modelInstance().getSkeletonInstance().setBoneVisible(bone, visible);
        });
    }

    /**
     * Applies a skeletal pose definition.
     *
     * @param definition pose data
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the definition or callback cannot be processed
     */
    @Api public void pose(ScriptValue definition, ScriptFunction callback) throws ScriptException {
        PoseDefinition poseDefinition = PoseDefinition.CODEC.parse(JsonOps.INSTANCE, GameData.object(definition)).getOrThrow();
        for (Float morph : poseDefinition.morphs().values()) {
            if (!Float.isFinite(morph)) throw new IllegalArgumentException("Non-finite morph weight");
        }
        for (PoseDefinition.BoneDefinition bone : poseDefinition.bones()) {
            TransformDefinition transform = bone.transform();
            if (!transform.translate().isFinite() || !transform.rotate().isFinite() || !transform.scale().isFinite()) {
                throw new IllegalArgumentException("Non-finite bone transform: " + bone.name());
            }
        }
        Pose pose = poseDefinition.toPose();
        animate(callback, posing -> posing.pose(pose));
    }

    /**
     * Reports the current animation state.
     *
     * @param callback callback receiving animation state
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void animation(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            ModelInstance instance = view.modelInstance();
            ModelPosing posing = instance.getPosing();
            Map<String, Object> state = new LinkedHashMap<>();
            state.put("clips", List.copyOf(instance.getModel().getAnimations().clips().keySet()));
            state.put("clip", posing.currentClip());
            state.put("time", posing.currentTime());
            state.put("playing", posing.isPlaying());
            return state;
        });
    }

    /**
     * Starts an animation clip.
     *
     * @param clip the animation clip name
     * @param loop whether the clip should loop
     * @param callback callback receiving whether the clip started
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void playClip(String clip, boolean loop, ScriptFunction callback) throws ScriptException {
        if (clip.isEmpty() || clip.length() > 256) throw new IllegalArgumentException("Expected an animation clip name");
        game.call(callback, () -> {
            requireOpen();
            return view.modelInstance().getPosing().play(clip, loop);
        });
    }

    /**
     * Pauses the current animation.
     *
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void pauseClip(ScriptFunction callback) throws ScriptException { animate(callback, ModelPosing::pause); }

    /**
     * Resumes the current animation.
     *
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void resumeClip(ScriptFunction callback) throws ScriptException { animate(callback, ModelPosing::resume); }

    /**
     * Stops the current pose or animation.
     *
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void stopPose(ScriptFunction callback) throws ScriptException { animate(callback, ModelPosing::stop); }

    /**
     * Seeks the current animation to a time in seconds.
     *
     * @param seconds the animation time
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void seekClip(Number seconds, ScriptFunction callback) throws ScriptException {
        float time = seconds.floatValue();
        if (!Float.isFinite(time) || time < 0) throw new IllegalArgumentException("Expected nonnegative animation time");
        animate(callback, posing -> posing.seek(time));
    }

    /**
     * Sets the playback speed of the current animation.
     *
     * @param factor the playback speed factor
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void clipSpeed(Number factor, ScriptFunction callback) throws ScriptException {
        float speed = factor.floatValue();
        if (!Float.isFinite(speed) || speed < 0 || speed > 64) throw new IllegalArgumentException("Expected an animation speed from 0 to 64");
        animate(callback, posing -> posing.setSpeed(speed));
    }

    private void animate(ScriptFunction callback, Consumer<ModelPosing> control) throws ScriptException {
        change(callback, () -> control.accept(view.modelInstance().getPosing()));
    }

    /**
     * Configures model layer display.
     *
     * @param axis the layer axis
     * @param first the first layer index
     * @param last the last layer index
     * @param spacing the distance between layers
     * @param panel whether to add an automatic panel
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void layers(String axis, int first, int last, Number spacing, boolean panel, ScriptFunction callback)
            throws ScriptException {
        float separation = spacing.floatValue();
        if (!(axis.equals("x") || axis.equals("y") || axis.equals("z")) || last < first
                || !Float.isFinite(separation) || separation < 0 || separation > 64) {
            throw new IllegalArgumentException("Invalid layer layout");
        }
        change(callback, () -> view.layers(axis, first, last, separation, panel));
    }

    /**
     * Closes the scene node.
     *
     * @param callback callback receiving whether the node was closed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void remove(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() { return view.isClosed(); }
    @Override public void close() { view.close(); }

    private void requireOpen() {
        if (isClosed()) throw new IllegalStateException("Scene node is closed");
    }

    private void change(ScriptFunction callback, Runnable action) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            action.run();
            return true;
        });
    }

    private void add(ScriptFunction callback, Supplier<View> action) throws ScriptException {
        game.call(callback, () -> {
            requireOpen();
            return own(game, action.get());
        });
    }

    static LightSource lightSource(ScriptValue definition) throws ScriptException {
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(definition));
        double x = options.numberInRange("x", 0, -30_000_000, 30_000_000);
        double y = options.numberInRange("y", 0, -30_000_000, 30_000_000);
        double z = options.numberInRange("z", 0, -30_000_000, 30_000_000);
        LightSource.Builder light = switch (options.string("type", "point")) {
            case "point" -> LightSource.point(x, y, z);
            case "area" -> LightSource.area(x, y, z, options.number("width", 1, .01F, 1024),
                    options.number("height", 1, .01F, 1024))
                    .rotation(options.number("yaw", 0, -360, 360), options.number("pitch", 0, -360, 360))
                    .twoSided(options.flag("twoSided", false));
            case "volumetric" -> LightSource.volumetric(x, y, z)
                    .medium(options.number("density", .08F, 0, 4), options.number("anisotropy", 0, -.9F, .9F));
            case "spot" -> LightSource.spot(x, y, z)
                    .rotation(options.number("yaw", 0, -360, 360), options.number("pitch", 0, -360, 360))
                    .shadows(options.flag("shadows", true))
                    .cone(options.number("innerAngle", 15, 0, 90), options.number("outerAngle", 25, 0, 90))
                    .baseRadius(options.number("baseRadius", 0, 0, 1024))
                    .medium(options.number("density", .08F, 0, 4), options.number("anisotropy", 0, -.9F, .9F));
            default -> throw new IllegalArgumentException("Unknown world light type");
        };
        int rgb = options.integer("color", 0xffffff, 0, 0xffffff);
        float kelvin = options.number("temperature", 0, 1000, 40000);
        light.range(options.number("range", 16, .01F, 1024))
                .intensity(options.number("intensity", 4, 0, 1024))
                .surfaceLighting(options.flag("surfaceLighting", true));
        if (kelvin != 0) light.temperature(kelvin);
        else light.color(LightColor.srgb((rgb >> 16 & 255) / 255F, (rgb >> 8 & 255) / 255F, (rgb & 255) / 255F));
        options.finish();
        return light.build();
    }
}

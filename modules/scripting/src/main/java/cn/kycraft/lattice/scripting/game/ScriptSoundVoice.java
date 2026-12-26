package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/** A script handle for an active local sound playback. */
public final class ScriptSoundVoice implements ReusableScriptHandle, ScriptHostResources.Resource {
    /** Operations provided by a local sound playback implementation. */
    public interface Playback {
        /**
         * Returns whether the playback has been closed.
         *
         * @return whether the playback has been closed
         */
        boolean isClosed();
        /**
         * Returns a serializable playback snapshot.
         *
         * @return the playback snapshot
         */
        Map<String, Object> snapshot();
        /**
         * Moves the playback to a position.
         *
         * @param position the new playback position
         */
        void move(Vec3 position);
        /**
         * Updates playback volume and pitch.
         *
         * @param volume the playback volume
         * @param pitch the playback pitch
         */
        void mix(float volume, float pitch);
        /**
         * Returns the current playback gain.
         *
         * @return the playback gain
         */
        float gain();
        /**
         * Returns the current playback pitch.
         *
         * @return the playback pitch
         */
        float pitch();
        /**
         * Sets the optional position supplier to follow.
         *
         * @param source the optional position supplier
         */
        void follow(@Nullable Supplier<Vec3> source);
        /** Closes the playback. */
        void close();
    }

    private final ScriptGame game;
    private final Playback playback;
    private float gain;
    private float pitch;
    private @Nullable ScriptAudioBus bus;

    private ScriptSoundVoice(ScriptGame game, Playback playback) {
        this.game = game;
        this.playback = playback;
        gain = playback.gain();
        pitch = playback.pitch();
    }

    static ScriptSoundVoice own(ScriptGame game, Playback playback) {
        ScriptSoundVoice handle = new ScriptSoundVoice(game, playback);
        game.hostResources.add(handle);
        return handle;
    }

    /**
     * Reports playback state.
     *
     * @param callback callback receiving the playback snapshot
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, playback::snapshot);
    }

    /**
     * Moves the playback to a fixed position.
     *
     * @param x the x coordinate
     * @param y the y coordinate
     * @param z the z coordinate
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void move(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 position = ScriptSound.position(x, y, z);
        game.call(callback, () -> {
            if (isClosed()) return false;
            playback.follow(null);
            playback.move(position);
            return true;
        });
    }

    /**
     * Updates playback volume and pitch.
     *
     * @param rawVolume the playback volume
     * @param rawPitch the playback pitch
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void mix(Number rawVolume, Number rawPitch, ScriptFunction callback) throws ScriptException {
        float volume = rawVolume.floatValue();
        float pitch = rawPitch.floatValue();
        if (!Float.isFinite(volume) || volume < 0 || volume > 16 || !Float.isFinite(pitch) || pitch < 0.5F || pitch > 2) {
            throw new IllegalArgumentException("Volume must be in [0, 16] and pitch in [0.5, 2]");
        }
        game.call(callback, () -> {
            if (isClosed()) return false;
            this.gain = volume;
            this.pitch = pitch;
            applyMix();
            return true;
        });
    }

    /**
     * Follows a scene node with a local offset.
     *
     * @param node the scene node to follow
     * @param x the x offset
     * @param y the y offset
     * @param z the z offset
     * @param callback callback receiving whether the update was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void follow(ScriptSceneNode node, Number x, Number y, Number z, ScriptFunction callback)
            throws ScriptException {
        if (!node.belongsTo(game)) throw new IllegalArgumentException("Scene node belongs to another package");
        Vec3 offset = ScriptSound.position(x, y, z);
        game.call(callback, () -> {
            if (isClosed()) return false;
            Vec3 position = node.worldPosition(offset);
            if (position == null) throw new IllegalStateException("Scene node is closed");
            playback.move(position);
            playback.follow(() -> node.worldPosition(offset));
            return true;
        });
    }

    /**
     * Routes playback through an audio bus.
     *
     * @param next the destination audio bus
     * @param callback callback receiving whether the route was applied
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void route(ScriptAudioBus next, ScriptFunction callback) throws ScriptException {
        if (next.game != game) throw new IllegalArgumentException("Audio bus belongs to another package");
        game.call(callback, () -> {
            if (isClosed()) return false;
            if (bus != null) bus.remove(this);
            bus = next;
            next.add(this);
            applyMix();
            return true;
        });
    }

    /**
     * Removes playback from its audio bus.
     *
     * @param callback callback receiving whether a route was removed
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void clearRoute(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed() || bus == null) return false;
            bus.remove(this);
            bus = null;
            applyMix();
            return true;
        });
    }

    void applyMix() { playback.mix(gain * (bus == null ? 1 : bus.gain()), pitch); }

    /**
     * Stops the playback.
     *
     * @param callback callback receiving whether playback was stopped
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void stop(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (isClosed()) return false;
            close();
            return true;
        });
    }

    @Override public boolean isClosed() {
        if (!playback.isClosed()) return false;
        if (bus != null) {
            bus.remove(this);
            bus = null;
        }
        return true;
    }

    @Override public void close() {
        playback.close();
        isClosed();
    }
}

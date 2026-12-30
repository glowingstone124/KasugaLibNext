package cn.kycraft.lattice.audio;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.mixins.modelling.ChannelSourceAccessor;
import com.mojang.blaze3d.audio.Channel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.sound.PlaySoundSourceEvent;
import net.neoforged.neoforge.client.event.sound.PlayStreamingSourceEvent;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.EXTEfx;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import org.jetbrains.annotations.Nullable;

/** Client-owned positional voices for registered sounds and live mono PCM sources. */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class SpatialAudio {
    private static final Set<Voice> VOICES = new LinkedHashSet<>();
    private SpatialAudio() {}
    /**
     * Starts a one-shot voice at a world position in blocks with linear gain and normal pitch. The
     * caller can close the returned handle on the client thread to stop it early.
     */
    public static Voice play(SoundEvent sound, SoundSource category, Vec3 position, float gain) {
        return play(sound, category, position, gain, 1, false);
    }

    /** Plays a world-space voice on the client thread with air absorption disabled. */
    public static Voice play(SoundEvent sound, SoundSource category, Vec3 position, float gain, float pitch,
                             boolean loop) {
        return play(sound, category, position, gain, pitch, loop, 0);
    }

    /**
     * Starts a voice on the client thread at a world position in blocks. Use mono audio for spatialization.
     * The mixer updates distance and high-frequency loss as the source and listener move. Devices without
     * the OpenAL effects extension retain the standard distance attenuation.
     *
     * @param gain nonnegative linear volume before the category slider
     * @param pitch positive playback rate multiplier
     * @param loop whether to repeat until the voice is closed or the client leaves the level
     * @param airAbsorption dimensionless OpenAL air absorption factor in [0, 10], fixed at startup.
     *                      Zero disables the effect and one uses the mixer's reference absorption.
     * @return the caller's handle to the playing sound. Close it to stop playback early.
     * @throws IllegalStateException when there is no client level
     * @throws IllegalArgumentException for nonfinite coordinates or invalid gain, pitch or absorption
     */
    public static Voice play(SoundEvent sound, SoundSource category, Vec3 position, float gain, float pitch,
                             boolean loop, float airAbsorption) {
        return start(sound, category, position, gain, pitch, loop, airAbsorption, null);
    }

    /**
     * Starts live mono synthesis on the client thread. The registered event supplies the subtitle,
     * range and resource-pack volume. The sound thread draws PCM from the callback at a fixed rate.
     * The game owns the streaming channel, including category volume, pause and device changes.
     * Update the source's controls via thread-safe snapshots and close the voice when leaving its scene.
     *
     * @param sound registered sound event with a resolvable entry
     * @param category mixer channel
     * @param position source position in world blocks
     * @param gain nonnegative linear volume before the category slider
     * @param airAbsorption OpenAL air absorption in [0, 10], zero for no absorption
     * @param source dedicated PCM callback for the lifetime of this voice
     * @return an owned voice, which can also finish on its own when the source returns zero
     * @throws IllegalStateException when there is no client level
     * @throws IllegalArgumentException for invalid position, gain or absorption
     * @throws NullPointerException when the PCM source is null
     */
    public static Voice playPcm(SoundEvent sound, SoundSource category, Vec3 position, float gain,
                                float airAbsorption, PcmSource source) {
        return start(sound, category, position, gain, 1, false, airAbsorption, Objects.requireNonNull(source));
    }

    private static Voice start(SoundEvent sound, SoundSource category, Vec3 position, float gain, float pitch,
                               boolean loop, float airAbsorption, @Nullable PcmSource source) {
        if (Minecraft.getInstance().level == null) throw new IllegalStateException("A spatial voice requires a client level");
        if (!Float.isFinite(airAbsorption) || airAbsorption < EXTEfx.AL_MIN_AIR_ABSORPTION_FACTOR
                || airAbsorption > EXTEfx.AL_MAX_AIR_ABSORPTION_FACTOR)
            throw new IllegalArgumentException("Expected an air absorption factor in [0, 10]");
        Voice voice = new Voice(sound, category, position, gain, pitch, loop, airAbsorption, source);
        Minecraft.getInstance().getSoundManager().play(voice);
        VOICES.add(voice);
        return voice;
    }
    /** Returns the current number of client voices, including those waiting for a channel. */
    public static int activeCount() { return VOICES.size(); }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        for (Voice voice : List.copyOf(VOICES)) voice.update(minecraft);
    }

    /** Configures a newly started buffered voice on the sound thread. */
    @SubscribeEvent public static void startStatic(PlaySoundSourceEvent event) { started(event.getSound(), event.getChannel()); }
    /** Configures a newly started streaming voice on the sound thread. */
    @SubscribeEvent public static void startStream(PlayStreamingSourceEvent event) { started(event.getSound(), event.getChannel()); }

    private static void started(SoundInstance instance, Channel channel) {
        if (!(instance instanceof Voice voice)) return;
        voice.started = true;
        if (voice.airAbsorption == 0 || !(channel instanceof ChannelSourceAccessor access)
                || !AL.getCapabilities().ALC_EXT_EFX) return;
        int source = access.lattice$getAudioSource();
        if (AL10.alIsSource(source)) AL10.alSourcef(source, EXTEfx.AL_AIR_ABSORPTION_FACTOR, voice.airAbsorption);
    }

    /** Client-observed state of a voice. Finished, failed and stopped are terminal states. */
    public enum State { STARTING, PLAYING, FINISHED, FAILED, STOPPED }

    /**
     * Client-thread handle for one level-bound source. Playback ends on level change or explicit close.
     * The mixer can retire the source earlier when the stream ends.
     */
    public static final class Voice extends AbstractTickableSoundInstance implements AutoCloseable {
        private final Object level = Minecraft.getInstance().level;
        private final float airAbsorption;
        private final @Nullable PcmSource pcm;
        private int ticks;
        private int waiting;
        private volatile boolean started;
        private State state = State.STARTING;
        private @Nullable Supplier<Vec3> positionSource;

        private Voice(SoundEvent sound, SoundSource category, Vec3 position, float gain, float pitch, boolean loop,
                      float airAbsorption, @Nullable PcmSource pcm) {
            super(sound, category, RandomSource.create());
            this.pcm = pcm;
            this.airAbsorption = airAbsorption;
            move(position);
            mix(gain, pitch);
            looping = loop;
            attenuation = SoundInstance.Attenuation.LINEAR;
        }

        /** Retains the selected event metadata and requests a streaming channel for live PCM. */
        @Override public @Nullable WeighedSoundEvents resolve(SoundManager manager) {
            WeighedSoundEvents event = super.resolve(manager);
            if (pcm != null && event != null && sound != SoundManager.EMPTY_SOUND
                    && sound != SoundManager.INTENTIONALLY_EMPTY_SOUND && !sound.shouldStream()) {
                sound = new Sound(sound.getLocation(), sound.getVolume(), sound.getPitch(), sound.getWeight(),
                        sound.getType(), true, false, sound.getAttenuationDistance());
            }
            return event;
        }

        /** NeoForge opens this stream after allocating the channel. Only file-backed events use the decoder. */
        @Override public CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound selected,
                                                                   boolean loop) {
            if (pcm == null) return super.getStream(buffers, selected, loop);
            return CompletableFuture.completedFuture(new PcmStream(pcm));
        }

        @Override public void tick() {}

        private void update(Minecraft minecraft) {
            if (level != minecraft.level || isStopped()) {
                close();
                return;
            }
            if (positionSource != null) {
                Vec3 position = positionSource.get();
                if (position == null) {
                    close();
                    return;
                }
                move(position);
            }
            if (minecraft.isPaused()) return;
            if (started) {
                if (!minecraft.getSoundManager().isActive(this)) {
                    finish(State.FINISHED);
                    return;
                }
                if (minecraft.options.getSoundSourceVolume(getSource()) <= 0) {
                    close();
                    return;
                }
                state = State.PLAYING;
                ticks++;
            } else if (++waiting > 60) {
                finish(State.FAILED);
            }
        }

        public void move(Vec3 position) {
            if (!Double.isFinite(position.lengthSqr())) throw new IllegalArgumentException("Expected a finite sound position");
            x = position.x;
            y = position.y;
            z = position.z;
        }

        /** Follows a client tick position source until it returns null or is explicitly cleared. */
        public void follow(@Nullable Supplier<Vec3> positionSource) {
            this.positionSource = positionSource;
        }

        public void mix(float gain, float pitch) {
            if (!Float.isFinite(gain) || gain < 0 || !Float.isFinite(pitch) || pitch <= 0) {
                throw new IllegalArgumentException("Expected nonnegative gain and positive pitch");
            }
            volume = gain;
            this.pitch = pitch;
        }

        @Override public boolean canStartSilent() { return volume == 0; }
        public State state() { return state; }
        public boolean closed() { return state != State.STARTING && state != State.PLAYING; }
        public float seconds() { return ticks / 20f; }
        public boolean isPlaying() { return !closed() && started && Minecraft.getInstance().getSoundManager().isActive(this); }
        public boolean failedToStart() { return state == State.FAILED; }
        public float gain() { return volume; }
        public float pitch() { return pitch; }
        public boolean looping() { return looping; }
        public Vec3 position() { return new Vec3(x, y, z); }
        /** True when the sound engine applies listener-relative attenuation and panning. */
        public boolean spatial() { return !relative; }
        @Override public void close() { finish(State.STOPPED); }
        private void finish(State end) {
            if (closed()) return;
            state = end;
            positionSource = null;
            stop();
            Minecraft.getInstance().getSoundManager().stop(this);
            VOICES.remove(this);
        }
    }
}

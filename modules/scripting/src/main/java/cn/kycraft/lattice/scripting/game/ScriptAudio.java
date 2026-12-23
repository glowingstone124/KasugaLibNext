package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import net.minecraft.resources.ResourceLocation;

/** Provides sound playback and audio controls for script-created scenes. */
public final class ScriptAudio implements ReusableScriptHandle {
    private final ScriptGame game;
    private final GameHandles<ResourceLocation, ScriptSound> sounds = new GameHandles<>();
    private final GameHandles<ResourceLocation, ScriptTrack> tracks = new GameHandles<>();
    private final GameHandles<String, ScriptAudioBus> buses = new GameHandles<>();

    ScriptAudio(ScriptGame game) { this.game = game; }

    /**
     * Returns a reusable handle for a sound resource.
     *
     * @param id sound resource id
     * @return reusable sound handle
     */
    @Api public ScriptSound sound(String id) {
        game.requireOwner();
        return sounds.get(GameData.id(id), key -> new ScriptSound(game, key));
    }

    /**
     * Returns a reusable handle for a scene track resource.
     *
     * @param resource track resource id
     * @return reusable track handle
     */
    @Api public ScriptTrack track(String resource) {
        game.requireOwner();
        return tracks.get(GameData.id(resource), key -> new ScriptTrack(game, key));
    }

    /**
     * Returns a client-side audio bus handle.
     *
     * @param id bus identifier
     * @return reusable audio bus handle
     */
    @Api public ScriptAudioBus bus(String id) {
        game.requireOwner();
        game.runtime.requireClient();
        return buses.get(GameData.name(id), key -> new ScriptAudioBus(game, key));
    }
}

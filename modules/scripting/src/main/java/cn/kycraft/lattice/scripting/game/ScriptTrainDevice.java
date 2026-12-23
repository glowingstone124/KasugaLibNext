package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.resources.ResourceLocation;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** A script handle for a Create train device. */
public final class ScriptTrainDevice implements ReusableScriptHandle {
    private final ScriptGame game;
    private final UUID train;
    private final ResourceLocation type;

    ScriptTrainDevice(ScriptGame game, UUID train, ResourceLocation type) {
        this.game = game;
        this.train = train;
        this.type = type;
    }

    /**
     * Returns the train entity identifier.
     *
     * @return the train UUID as a string
     */
    @Api public String train() { return train.toString(); }

    /**
     * Returns the device type identifier.
     *
     * @return the device resource identifier
     */
    @Api public String type() { return type.toString(); }

    /**
     * Reads the current device data.
     *
     * @param done callback receiving device data or {@code null}
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            String value = game.create().provider().getTrainDevice(game.runtime.server(), train, type);
            if (value == null) return null;
            Map<String, Object> snapshot = new LinkedHashMap<>();
            snapshot.put("data", GameData.decode(value));
            return snapshot;
        });
    }

    /**
     * Writes device data for the declaring script package.
     *
     * @param data the new device data
     * @param done callback receiving the provider result
     * @throws ScriptException if the data or callback cannot be processed
     */
    @Api public void set(ScriptValue data, ScriptFunction done) throws ScriptException {
        if (!game.contentOwner || !game.packageName.equals(type.getNamespace())) {
            throw new IllegalStateException("Train devices can be written by the declaring script package");
        }
        String encoded = GameData.encode(data, ScriptWorldData.MAX_VALUE_LENGTH);
        game.call(done, () -> game.create().provider().setTrainDevice(game.runtime.server(), train, type, encoded));
    }
}

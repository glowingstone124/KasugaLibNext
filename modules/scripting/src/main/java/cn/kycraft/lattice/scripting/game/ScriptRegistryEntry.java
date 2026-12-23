package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.resources.ResourceLocation;

/** Provides access to one value in a native script registry. */
public final class ScriptRegistryEntry implements ReusableScriptHandle {
    record Value(String json) {}

    private final ScriptGame game;
    private final ScriptRegistry registry;
    private final ResourceLocation id;

    ScriptRegistryEntry(ScriptGame game, ScriptRegistry registry, ResourceLocation id) {
        this.game = game;
        this.registry = registry;
        this.id = id;
    }

    /**
     * Returns the entry ID.
     *
     * @return the entry resource location
     */
    @Api public String id() { return id.toString(); }
    /**
     * Returns the owning registry.
     *
     * @return the registry handle
     */
    @Api public ScriptRegistry registry() { return registry; }

    /**
     * Reads the decoded registry value.
     *
     * @param done the callback receiving the value or {@code null} when absent
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api public void get(ScriptFunction done) throws ScriptException {
        game.call(done, () -> {
            Value value = registry.nativeRegistry().get(id);
            return value == null ? null : GameData.decode(value.json());
        });
    }
}

package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;

import java.util.Locale;
import java.util.Map;

/** Script handle for a registered status effect type. */
public final class ScriptEffect implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation id;

    ScriptEffect(ScriptGame game, ResourceLocation id) {
        this.game = game;
        this.id = id;
    }

    /**
     * Returns the effect resource id.
     *
     * @return effect id
     */
    @Api public String id() { return id.toString(); }

    /**
     * Reads effect metadata.
     *
     * @param callback completion callback
     * @throws ScriptException if the callback cannot be invoked
     */
    @Api
    public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> snapshot(id, resolve(id).value()));
    }

    static Holder<MobEffect> resolve(ResourceLocation id) {
        return BuiltInRegistries.MOB_EFFECT.getHolder(id)
                .orElseThrow(() -> new IllegalArgumentException("Unknown status effect: " + id));
    }

    static Map<String, Object> snapshot(ResourceLocation id, MobEffect effect) {
        return Map.of("id", id.toString(), "category", effect.getCategory().name().toLowerCase(Locale.ROOT),
                "color", effect.getColor() & 0xffffff, "instantaneous", effect.isInstantenous());
    }
}

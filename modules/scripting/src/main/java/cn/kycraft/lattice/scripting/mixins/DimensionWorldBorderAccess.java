package cn.kycraft.lattice.scripting.mixins;

import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import java.util.List;

/** Exposes the listener collection maintained by a world border. */
@Mixin(WorldBorder.class)
public interface DimensionWorldBorderAccess {
    /**
     * Returns the registered border-change listeners.
     *
     * @return the border-change listener list
     */
    @Invoker("getListeners")
    List<BorderChangeListener> lattice$getListeners();
}

package cn.kycraft.lattice.scripting.mixins;

import net.minecraft.world.level.border.BorderChangeListener;
import net.minecraft.world.level.border.WorldBorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes the target world border from a delegated border listener. */
@Mixin(BorderChangeListener.DelegateBorderChangeListener.class)
public interface DimensionBorderDelegateAccess {
    /**
     * Returns the world border targeted by the delegate.
     *
     * @return the delegated world border
     */
    @Accessor("worldBorder")
    WorldBorder lattice$getTarget();
}

package cn.kycraft.lattice.mixins.modelling;

import net.minecraft.world.entity.WalkAnimationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Mixin accessors for the walk animation values used by camera rendering. */
@Mixin(WalkAnimationState.class)
public interface CameraWalkAnimationAccessor {
    /**
     * Returns the previous walk speed.
     *
     * @return previous walk speed
     */
    @Accessor("speedOld") float lattice$previousSpeed();
    /**
     * Sets the previous walk speed.
     *
     * @param value previous walk speed
     */
    @Accessor("speedOld") void lattice$previousSpeed(float value);
    /**
     * Returns the current walk speed.
     *
     * @return current walk speed
     */
    @Accessor("speed") float lattice$speed();
    /**
     * Sets the current walk speed.
     *
     * @param value current walk speed
     */
    @Accessor("speed") void lattice$speed(float value);
    /**
     * Returns the walk animation position.
     *
     * @return walk animation position
     */
    @Accessor("position") float lattice$position();
    /**
     * Sets the walk animation position.
     *
     * @param value walk animation position
     */
    @Accessor("position") void lattice$position(float value);
}

package cn.kycraft.lattice.mixins.modelling;
import net.minecraft.network.syncher.SynchedEntityData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
/** Mixin accessor for synchronized entity data used by camera entity snapshots. */
@Mixin(SynchedEntityData.class) public interface CameraEntityDataAccessor {
    /**
     * Returns the synchronized entity data items.
     *
     * @return entity data items by id
     */
    @Accessor("itemsById") SynchedEntityData.DataItem<?>[] lattice$items();
}

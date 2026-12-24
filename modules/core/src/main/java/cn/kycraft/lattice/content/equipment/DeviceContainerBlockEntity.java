package cn.kycraft.lattice.content.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Common storage, lifecycle and client updates for standalone and rack-mounted equipment.
 *
 * @param <I> the concrete inventory retained by the block entity
 */
public class DeviceContainerBlockEntity<I extends DeviceInventory> extends BlockEntity
        implements DeviceContainer.Host {
    private final I devices;

    /**
     * Retains the supplied inventory for this placed host.
     *
     * @param type registered block entity type
     * @param pos host position
     * @param state block state at creation
     * @param devices inventory to own and synchronize
     */
    public DeviceContainerBlockEntity(
            BlockEntityType<?> type, BlockPos pos, BlockState state, I devices) {
        super(type, pos, state);
        this.devices = devices;
    }

    /**
     * Exposes the same inventory supplied at construction.
     *
     * @return the live inventory retained by this block entity
     */
    @Override
    public I devices() {
        return devices;
    }

    /**
     * Marks the block entity dirty and sends a block update with flag 3 when it is attached to a level.
     */
    @Override
    public void devicesChanged() {
        setChanged();
        if (level != null)
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    /**
     * Saves and closes the stationary inventory runtimes before forwarding removal to the block entity.
     */
    @Override
    public void setRemoved() {
        devices().closeRuntimes();
        super.setRemoved();
    }

    /**
     * Serializes the block entity without positional metadata, including its device inventory.
     *
     * @param registries registry lookup used for item serialization
     * @return the state to send to a tracking client
     */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    /**
     * Creates the vanilla update packet for this instance.
     *
     * @return the packet for a tracking client
     */
    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    /**
     * Writes the superclass state followed by the physical device items.
     *
     * @param tag destination block entity data
     * @param registries registry lookup for the stored stacks
     */
    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        devices.write(tag, registries);
    }

    /**
     * Restores the superclass state and reconciles the inventory with the stored items.
     *
     * @param tag serialized block entity data
     * @param registries registry lookup for resolving stored stacks
     */
    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        devices.read(tag, registries);
    }
}

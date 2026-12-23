package cn.kycraft.lattice.content.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** Common storage, lifecycle and client updates for standalone and rack-mounted equipment. */
public class DeviceContainerBlockEntity<I extends DeviceInventory> extends BlockEntity
        implements DeviceContainer.Host {
    private final I devices;

    public DeviceContainerBlockEntity(
            BlockEntityType<?> type, BlockPos pos, BlockState state, I devices) {
        super(type, pos, state);
        this.devices = devices;
    }

    @Override
    public I devices() {
        return devices;
    }

    @Override
    public void devicesChanged() {
        setChanged();
        if (level != null)
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
    }

    @Override
    public void setRemoved() {
        devices().closeRuntimes();
        super.setRemoved();
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        devices.write(tag, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        devices.read(tag, registries);
    }
}

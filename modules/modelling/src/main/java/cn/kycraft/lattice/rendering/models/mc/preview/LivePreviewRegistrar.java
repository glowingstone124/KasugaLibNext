package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.LatticeApplication;
import cn.kycraft.lattice.registration.minecraft.block.BlockReg;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityReg;
import io.micronaut.context.annotation.Context;
import jakarta.annotation.PostConstruct;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;

import java.util.Collection;

/**
 * Programmatic registration of the live preview block and its block entity.
 *
 * <p>The block is registered as {@code lattice:lattice_preview} without a block item, without a
 * loot table and without a creative tab entry. The block entity is registered as
 * {@code lattice:lattice_preview} and bound to the proxy composition through
 * {@link LivePreviewProxy}.
 */
@Context
public final class LivePreviewRegistrar {
    /** Registry path shared by the block and block entity. */
    public static final String ID = "lattice_preview";
    private static volatile BlockReg<LivePreviewBlock> blockRegistration;
    private static volatile BlockEntityReg<LivePreviewBlockEntity> blockEntityRegistration;

    /** Creates the bean; registration runs once during the mod construction phase. */
    public LivePreviewRegistrar() {
    }

    @PostConstruct
    public void init() {
        register();
    }

    /**
     * Registers the preview block and block entity with the Lattice application registry.
     * Repeated calls are ignored once registration has been prepared.
     */
    public static synchronized void register() {
        if (blockRegistration != null) {
            return;
        }
        BlockReg<LivePreviewBlock> block = BlockReg.of(ID, LivePreviewBlock::new)
                .mapColor(MapColor.NONE)
                .noOcclusion()
                .noLootTable()
                .strength(1.0f)
                .sound(SoundType.METAL)
                .pushReaction(PushReaction.NORMAL)
                .setParent(LatticeApplication.REGISTRY);
        BlockEntityReg<LivePreviewBlockEntity> blockEntity = new BlockEntityReg<>(
                ID,
                registration -> (pos, state) -> new LivePreviewBlockEntity(registration.getEntry(), pos, state)
        );
        blockEntity.withProperty(Collection.class, values -> {
            values.add(block.getEntry());
            return values;
        });
        blockEntity.onRegistered(type -> LivePreviewProxy.register(type, blockEntity.getResourceLocation()));
        blockEntity.setParent(LatticeApplication.REGISTRY);
        blockRegistration = block;
        blockEntityRegistration = blockEntity;
    }

    /**
     * Returns the registered preview block.
     *
     * @return the preview block instance
     * @throws IllegalStateException if registration has not completed yet
     */
    public static Block block() {
        BlockReg<LivePreviewBlock> registration = blockRegistration;
        if (registration == null) {
            throw new IllegalStateException("Live preview block registration is not ready");
        }
        return registration.getEntry();
    }

    /**
     * Returns the registered preview block entity type.
     *
     * @return the preview block entity type
     * @throws IllegalStateException if registration has not completed yet
     */
    public static BlockEntityType<LivePreviewBlockEntity> blockEntityType() {
        BlockEntityReg<LivePreviewBlockEntity> registration = blockEntityRegistration;
        if (registration == null) {
            throw new IllegalStateException("Live preview block entity registration is not ready");
        }
        return registration.getEntry();
    }
}

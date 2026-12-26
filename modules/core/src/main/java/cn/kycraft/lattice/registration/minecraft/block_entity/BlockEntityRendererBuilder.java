package cn.kycraft.lattice.registration.minecraft.block_entity;

import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Constructs the client renderer that Minecraft associates with a block entity type.
 * Supply the builder through {@link cn.kycraft.lattice.registration.beans.rendering.RenderingRegistry}.
 *
 * @param <T> block entity type rendered by this builder
 */
public interface BlockEntityRendererBuilder<T extends BlockEntity> {
    /**
     * Builds a renderer from the provider context passed by Minecraft.
     *
     * @param context Minecraft's block entity renderer construction context
     * @return renderer for block entities of type {@code T}
     */
    BlockEntityRenderer<T> build(BlockEntityRendererProvider.Context context);
}

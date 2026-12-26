package cn.kycraft.lattice.registration.beans.rendering;


import cn.kycraft.lattice.content.document.DocumentComponentType;
import cn.kycraft.lattice.registration.lattice.document.DocumentComponentRendererSupplier;
import cn.kycraft.lattice.registration.minecraft.block_entity.BlockEntityRendererBuilder;
import cn.kycraft.lattice.registration.minecraft.entity.EntityRendererBuilder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

import java.util.function.Supplier;

/**
 * Registers the client renderers associated with Minecraft entity types, block entity
 * types and Lattice document components. Pass the client-only factories as suppliers:
 * the built-in dedicated-server registry accepts these registrations without evaluating them.
 */
public interface RenderingRegistry {
    /**
     * Associates a block entity type with a client renderer builder. On an enabled client the
     * outer supplier is evaluated at registration; Minecraft supplies the rendering context
     * when constructing the renderer. The built-in client setting can disable this registration.
     *
     * @param <T> block entity type drawn by the renderer
     * @param blockEntityType registered Minecraft block entity type
     * @param supplier supplier of the builder for Minecraft's renderer-provider context
     */
    public <T extends BlockEntity> void registerBlockEntityRenderer(BlockEntityType<T> blockEntityType, Supplier<BlockEntityRendererBuilder<T>> supplier);

    /**
     * Associates an entity type with a client renderer builder. The built-in client registry
     * obtains the builder at registration and delegates renderer creation to it when Minecraft
     * provides a context.
     *
     * @param <E> entity type drawn by the renderer
     * @param validEntity registered Minecraft entity type
     * @param provider supplier of the context-aware renderer builder
     */
    <E extends Entity> void registerEntityRenderer(EntityType<E> validEntity, Supplier<EntityRendererBuilder<E>> provider);

    /**
     * Associates a document component type with the renderer for its values. The built-in
     * client registry resolves both supplier layers at registration and stores the renderer
     * itself for subsequent item draws.
     *
     * @param <T> Java representation of this component's value
     * @param <S> document component type carrying values of type {@code T}
     * @param componentType registered document component type
     * @param rendererSupplier outer factory providing the typed component renderer supplier
     */
    public <T, S extends DocumentComponentType<T>> void registerDocumentComponentRenderer(S componentType, Supplier<DocumentComponentRendererSupplier<T>> rendererSupplier);
}

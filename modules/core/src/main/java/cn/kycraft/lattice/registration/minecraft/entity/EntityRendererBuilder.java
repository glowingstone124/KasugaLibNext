package cn.kycraft.lattice.registration.minecraft.entity;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.world.entity.Entity;

/**
 * Constructs a client renderer when Minecraft provides the entity renderer's context.
 * Pass the builder as the value of a registration supplier.
 *
 * @param <T> Minecraft entity type rendered by this builder
 */
public interface EntityRendererBuilder<T extends Entity> {
    /**
     * Creates the renderer used for the registered entity type.
     *
     * @param context Minecraft's entity renderer construction context
     * @return renderer for entities of type {@code T}
     */
    EntityRenderer<T> build(EntityRendererProvider.Context context);
}

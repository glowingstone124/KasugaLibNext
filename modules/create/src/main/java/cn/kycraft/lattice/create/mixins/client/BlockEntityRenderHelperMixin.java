package cn.kycraft.lattice.create.mixins.client;

import cn.kycraft.lattice.create.client.rendering.SchematicProxyRenderer;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelBlockEntity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.simibubi.create.foundation.render.BlockEntityRenderHelper;
import net.createmod.catnip.levelWrappers.SchematicLevel;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Supply missing renderers only for deployed schematics. Moving contraptions own live proxies. */
@Mixin(value = BlockEntityRenderHelper.class, remap = false)
abstract class BlockEntityRenderHelperMixin {
    @WrapOperation(method = "renderBlockEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;getRenderer(Lnet/minecraft/world/level/block/entity/BlockEntity;)Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;"))
    private static @Nullable BlockEntityRenderer<?> lattice$schematicRenderer(
            BlockEntityRenderDispatcher dispatcher, BlockEntity entity, Operation<BlockEntityRenderer<?>> original
    ) {
        BlockEntityRenderer<?> renderer = original.call(dispatcher, entity);
        if (renderer == null && entity instanceof ProxyModelBlockEntity && entity.getLevel() instanceof SchematicLevel) {
            return SchematicProxyRenderer.INSTANCE;
        }
        return renderer;
    }
}

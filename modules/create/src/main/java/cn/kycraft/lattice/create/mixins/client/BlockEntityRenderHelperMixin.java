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

/** Draw schematic proxy geometry before block entity overlays. Moving contraptions own live proxies. */
@Mixin(value = BlockEntityRenderHelper.class, remap = false)
abstract class BlockEntityRenderHelperMixin {
    @WrapOperation(method = "renderBlockEntities", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;getRenderer(Lnet/minecraft/world/level/block/entity/BlockEntity;)Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;"))
    private static @Nullable BlockEntityRenderer<?> lattice$schematicRenderer(
            BlockEntityRenderDispatcher dispatcher, BlockEntity entity, Operation<BlockEntityRenderer<BlockEntity>> original
    ) {
        BlockEntityRenderer<BlockEntity> renderer = original.call(dispatcher, entity);
        if (!(entity instanceof ProxyModelBlockEntity) || !(entity.getLevel() instanceof SchematicLevel)) {
            return renderer;
        }
        if (renderer == null) return SchematicProxyRenderer.INSTANCE;
        return (BlockEntityRenderer<ProxyModelBlockEntity>) (proxy, tick, pose, buffers, light, overlay) -> {
            SchematicProxyRenderer.INSTANCE.render(proxy, tick, pose, buffers, light, overlay);
            renderer.render(proxy, tick, pose, buffers, light, overlay);
        };
    }
}

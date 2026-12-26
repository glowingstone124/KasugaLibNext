package cn.kycraft.lattice.compat.iris.mixin;

import cn.kycraft.lattice.rendering.models.mc.api.item.ItemModelRenderers;
import com.mojang.blaze3d.vertex.PoseStack;
import net.irisshaders.iris.api.v0.IrisApi;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps built-in Lattice hand models out of the first-person camera player's shadow. */
@Mixin(ItemInHandLayer.class)
abstract class IrisItemInHandLayerMixin {
    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void lattice$filterFirstPersonItemShadow(LivingEntity holder, ItemStack stack,
            ItemDisplayContext display, HumanoidArm arm, PoseStack pose, MultiBufferSource buffers,
            int packedLight, CallbackInfo ci) {
        Minecraft minecraft = Minecraft.getInstance();
        if (holder == minecraft.player && minecraft.options.getCameraType().isFirstPerson()
                && minecraft.gameRenderer.getMainCamera().getEntity() == holder
                && ItemModelRenderers.binding(stack.getItem()) != null
                && IrisApi.getInstance().isRenderingShadowPass()) {
            ci.cancel();
        }
    }
}

package cn.kycraft.lattice.mixins.modelling;

import cn.kycraft.lattice.rendering.buffer.TerrainSectionUse;
import cn.kycraft.lattice.rendering.buffer.VertexBufferRetirement;
import cn.kycraft.lattice.rendering.output.mc.TerrainGridPreparation;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ViewArea.class)
abstract class ViewAreaBufferMixin {
    @Shadow @Final protected LevelRenderer levelRenderer;
    @Shadow public SectionRenderDispatcher.RenderSection[] sections;
    @Unique private TerrainSectionUse lattice$use;
    @Unique private boolean lattice$lazy;
    @Unique private boolean lattice$firstPlacement;

    @WrapMethod(method = "createSections")
    private void lattice$createSections(SectionRenderDispatcher dispatcher, Operation<Void> original) {
        TerrainSectionUse use = TerrainSectionUse.forRenderer(levelRenderer);
        VertexBufferRetirement.buildSections(use, () -> {
            TerrainGridPreparation.Grid staged = TerrainGridPreparation.take((ViewArea)(Object)this, dispatcher);
            lattice$firstPlacement = staged != null;
            lattice$lazy = VertexBufferRetirement.allocateOnUse();
            if (staged != null) {
                lattice$use = staged.use();
                sections = staged.sections();
                return;
            }
            lattice$use = use;
            original.call(dispatcher);
        });
    }

    // A fresh plan is a Cartesian product of independent x/y/z coordinates.
    // One row and column suffice to check the first placement. Never skip a later
    // reposition or one that differs from the hint, even across the wrap seam.
    @Inject(method = "repositionCamera", at = @At("HEAD"), cancellable = true)
    private void lattice$firstCamera(double x, double z, CallbackInfo callback) {
        if (!lattice$firstPlacement) return;
        lattice$firstPlacement = false;
        int width = ((ViewArea)(Object)this).getViewDistance()*2+1;
        int plane = sections.length / width;
        int left = (int)Math.ceil(x) - 8 - width*8;
        int back = (int)Math.ceil(z) - 8 - width*8;
        for (int i = 0; i < width; i++) {
            if (sections[i].getOrigin().getX() != left+Math.floorMod(i*16-left,width*16)
                    || sections[i*plane].getOrigin().getZ() != back+Math.floorMod(i*16-back,width*16)) return;
        }
        callback.cancel();
    }

    // Only replace the array in the release loop. Occlusion jobs keep the original indices.
    @ModifyExpressionValue(method = "releaseAllBuffers", at = @At(value = "FIELD",
            target = "Lnet/minecraft/client/renderer/ViewArea;sections:[Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;"))
    private SectionRenderDispatcher.RenderSection[] lattice$usedSections(SectionRenderDispatcher.RenderSection[] source) {
        if (lattice$use == null) return source;
        SectionRenderDispatcher.RenderSection[] used = lattice$use.retire();
        return lattice$lazy ? used : source;
    }
}

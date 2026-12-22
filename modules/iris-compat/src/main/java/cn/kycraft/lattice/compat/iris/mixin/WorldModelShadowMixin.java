package cn.kycraft.lattice.compat.iris.mixin;

import cn.kycraft.lattice.rendering.models.mc.registry.PipelineRegistry;
import cn.kycraft.lattice.rendering.models.mc.source.model.ModelResourceReadiness;
import com.mojang.blaze3d.vertex.PoseStack;
import net.irisshaders.iris.mixin.LevelRendererAccessor;
import net.irisshaders.iris.shadows.ShadowRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Adds Lattice's mounted world geometry to Iris's terrain shadows. */
@Pseudo
@Mixin(value = ShadowRenderer.class, remap = false)
public abstract class WorldModelShadowMixin {
    @Shadow @Final private boolean shouldRenderTerrain;

    @Inject(method = "renderShadows", at = @At(value = "INVOKE", target =
            "Lnet/irisshaders/iris/shadows/ShadowRenderer;copyPreTranslucentDepth(Lnet/irisshaders/iris/mixin/LevelRendererAccessor;)V"),
            require = 0)
    private void lattice$renderModelShadows(LevelRendererAccessor levelRenderer, Camera camera, CallbackInfo ci) {
        if (!shouldRenderTerrain || !ModelResourceReadiness.isReady()) return;
        var backend = PipelineRegistry.backend();
        if (backend == null) return;
        var minecraft = Minecraft.getInstance();
        backend.renderIrisShadows(new PoseStack(), camera, ShadowRenderer.FRUSTUM,
                ShadowRenderer.MODELVIEW, ShadowRenderer.PROJECTION, minecraft);
    }
}

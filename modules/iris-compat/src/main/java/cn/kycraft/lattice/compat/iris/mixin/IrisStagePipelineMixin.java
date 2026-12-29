package cn.kycraft.lattice.compat.iris.mixin;

import cn.kycraft.lattice.compat.iris.stages.IrisShaderPair;
import cn.kycraft.lattice.compat.iris.stages.IrisStagePreparation;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.pipeline.programs.ShaderKey;
import net.irisshaders.iris.pipeline.programs.ShaderMap;
import net.minecraft.client.renderer.ShaderInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Function;

@Pseudo
@Mixin(value = IrisRenderingPipeline.class, remap = false)
abstract class IrisStagePipelineMixin implements IrisStagePreparation.PipelineHook {
    @WrapOperation(method = "<init>", at = @At(value = "NEW", target = "net/irisshaders/iris/pipeline/programs/ShaderMap"))
    private ShaderMap lattice$buildMap(Function<ShaderKey, ShaderInstance> factory, Operation<ShaderMap> construct) {
        Function<ShaderKey, ShaderInstance> checked = key -> IrisShaderPair.create(key, factory);
        return IrisStagePreparation.shaderMap(() -> construct.call(checked));
    }

    @Inject(method = "destroy", at = @At("HEAD"))
    private void lattice$release(CallbackInfo info) {
        IrisStagePreparation.destroyed(this);
    }
}

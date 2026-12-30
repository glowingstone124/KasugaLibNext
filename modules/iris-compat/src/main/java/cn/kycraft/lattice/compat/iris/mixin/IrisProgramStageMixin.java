package cn.kycraft.lattice.compat.iris.mixin;

import cn.kycraft.lattice.compat.iris.stages.IrisShaderPair;
import cn.kycraft.lattice.compat.iris.stages.IrisStagePreparation;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.preprocessor.GlslPreprocessor;
import com.mojang.blaze3d.shaders.Program;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.InputStream;

@Mixin(Program.class)
abstract class IrisProgramStageMixin implements IrisStagePreparation.NativeStage {
    @Shadow private int id;
    @Override public int lattice$stageId() { return id; }

    @Override
    public boolean lattice$detachStage(int expected) {
        if (id != expected) return false;
        id = -1;
        return true;
    }

    @WrapMethod(method = "compileShader")
    private static Program lattice$compile(Program.Type type, String name, InputStream input, String pack,
                                           GlslPreprocessor preprocessor, Operation<Program> compile) {
        try (IrisShaderPair.Attempt attempt = IrisShaderPair.start(type, name);
             IrisStagePreparation.Claim claim = IrisStagePreparation.start(type, name)) {
            Program result = compile.call(type, name, input, pack, preprocessor);
            if (attempt != null) attempt.registered(result);
            return result;
        }
    }

    @Inject(method = "compileShaderInternal", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;glCompileShader(I)V"), cancellable = true)
    private static void lattice$match(Program.Type type, String name, InputStream input, String pack,
                                      GlslPreprocessor preprocessor, CallbackInfoReturnable<Integer> result,
                                      @Local(ordinal = 0) int shader) {
        int retained = IrisStagePreparation.match(type, name, shader);
        if (retained != 0) result.setReturnValue(retained);
    }

    @ModifyExpressionValue(method = "compileShaderInternal", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/platform/GlStateManager;glCreateShader(I)I"))
    private static int lattice$created(int shader, Program.Type type, String name) {
        IrisShaderPair.created(type, name, shader);
        return shader;
    }
}

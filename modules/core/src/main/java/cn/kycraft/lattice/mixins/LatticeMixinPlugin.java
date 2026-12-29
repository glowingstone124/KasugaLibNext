package cn.kycraft.lattice.mixins;

import cn.kycraft.lattice.inject.mixins.ServiceMixinPlugin;
import org.spongepowered.asm.service.MixinService;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

public class LatticeMixinPlugin extends ServiceMixinPlugin {
    @Override
    public List<String> getMixins() {
        // Supply optional classes through the plugin contract; adding a new
        // config from onLoad mutates MixinProcessor's active config iterator.
        String marker = "cn/kycraft/lattice/mixins/modelling/PeelShaderLoaderMixin.class";
        try (InputStream resource = MixinService.getService().getResourceAsStream(marker)) {
            if (resource == null) return List.of();
            if (org.spongepowered.asm.mixin.MixinEnvironment.getCurrentEnvironment().getSide()
                    != org.spongepowered.asm.mixin.MixinEnvironment.Side.CLIENT)
                return List.of("modelling.CameraChunkServerMixin", "modelling.CameraEntityDataAccessor",
                        "modelling.ModelCollisionLevelMixin");
            List<String> mixins = new ArrayList<>(List.of(
                    "modelling.MinecraftFrameOutputMixin", "modelling.HeadlessGlfwMixin",
                    "modelling.WorldUiKeyboardMixin",
                    "modelling.HeadlessWindowMixin", "modelling.HeadlessMinecraftMixin", "modelling.HeadlessRenderSystemMixin", "modelling.CameraEntityDataAccessor",
                    "modelling.CameraChunkServerMixin", "modelling.ModelCollisionLevelMixin", "modelling.WorldViewBiomeAccessor",
                    "modelling.WorldViewLevelDataAccessor", "modelling.WorldViewClientLevelAccessor",
                    "modelling.WorldViewChunkLightMixin", "modelling.WorldViewConnectionAccessor",
                    "modelling.CameraNearPlaneAccessor", "modelling.CameraWalkAnimationAccessor",
                    "modelling.WorldViewFogAccessor",
                    "modelling.WorldViewGameRendererMixin", "modelling.PlayerCameraAccessor",
                    "modelling.WorldViewLevelRendererMixin", "modelling.WorldViewAreaAccessor",
                    "modelling.WorldViewChunkRegionMixin", "modelling.WorldViewEntityRendererMixin",
                    "modelling.WorldViewParticleEngineMixin", "modelling.WorldViewSodiumSliceMixin",
                    "modelling.WorldViewSodiumMixin",
                    "modelling.WorldViewSodiumAssetJobMixin",
                    "modelling.WorldViewShaderMixin", "modelling.WorldViewGaussianSamplerMixin", "modelling.WorldViewSkyColorMixin",
                    "modelling.ShaderSamplerAccessor", "modelling.ChannelSourceAccessor", "modelling.ChannelLifetimeMixin",
                    "modelling.VertexBufferReleaseMixin", "modelling.ViewAreaBufferMixin",
                    "modelling.SectionBufferAccessMixin", "modelling.TerrainJobMixin",
                    "modelling.TerrainRebuildTaskMixin", "modelling.TerrainUploadQueueMixin",
                    "modelling.WorldViewMinecraftAccessor", "modelling.WorldViewNativeBuffersAccessor",
                    "modelling.WorldViewSkyBuffersAccessor", "modelling.WorldViewOutlineBuffersAccessor",
                    "modelling.WorldViewBufferPoolMixin", "modelling.WorldViewVanillaChunkJobMixin",
                    "modelling.WorldViewOptionsMixin",
                    "modelling.WorldViewQualityMixin", "modelling.WorldViewLeafQualityMixin", "modelling.WorldViewAssetsMixin",
                    "modelling.PeelShaderLoaderMixin",
                    "modelling.PeelChunkRendererMixin",
                    "modelling.PeelWorldRendererMixin",
                    "modelling.WeatherLevelRendererMixin",
                    "modelling.ClientCommandGuardMixin"));
            addWhenPresent(mixins, "me/cortex/voxy/client/core/NormalRenderPipeline.class", "modelling.VoxyTerrainDepthMixin");
            addWhenPresent(mixins, "me/cortex/voxy/client/core/RenderResourceReuse.class", "modelling.VoxyGeometryMixin");
            addWhenPresent(mixins, "me/cortex/voxy/client/core/IGetVoxyRenderSystem.class", "modelling.VoxySceneMixin");
            addWhenPresent(mixins, "me/cortex/voxy/client/VoxyClientInstance.class", "modelling.VoxySessionMixin");
            addWhenPresent(mixins, "me/cortex/voxy/client/config/VoxyConfig.class", "modelling.VoxyDimensionMixin");
            addWhenPresent(mixins, "me/cortex/voxy/common/world/service/VoxelIngestService.class", "modelling.VoxyIngestMixin");
            return mixins;
        } catch (java.io.IOException exception) {
            throw new IllegalStateException("Cannot inspect optional modelling mixins", exception);
        }
    }

    private static void addWhenPresent(List<String> mixins, String target, String mixin) throws java.io.IOException {
        try (InputStream resource = MixinService.getService().getResourceAsStream(target)) {
            if (resource != null) mixins.add(mixin);
        }
    }
}

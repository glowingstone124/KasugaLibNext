package cn.kycraft.lattice.rendering.effect.builtin.cloud;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.effect.*;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPhase;
import cn.kycraft.lattice.rendering.effect.pipeline.RenderPipelineDescriptor;
import cn.kycraft.lattice.rendering.cloud.gl.CloudVolumeRenderer;
import cn.kycraft.lattice.rendering.cloud.SkyCloudField;
import cn.kycraft.lattice.rendering.cloud.SkyCloudSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * Client controls for the continuous weather field and individually placed cumulonimbus clouds. Both draw after weather in world views; the global replacement switch and the sky-field switch are independent.
 */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class CloudEffects {
    private static EffectRenderPipeline<CumulonimbusCloud> pipeline;
    private static CloudEffectRenderer renderer;
    private static PipelineRegistration skyPipeline;
    private static SkyCloudField sky = new SkyCloudField(SkyCloudSettings.DEFAULT);
    private static ClientLevel previousLevel;
    private static volatile boolean enabled, skyEnabled = true;
    private CloudEffects() {}

    /**
     * Registers the volumetric cloud pipelines.
     *
     * @param registrar render pipeline registrar
     */
    public static synchronized void initialize(RenderPipelineRegistrar registrar) {
        if (pipeline != null && pipeline.isActive()) return;
        renderer = new CloudEffectRenderer();
        skyPipeline = registrar.world(RenderPipelineDescriptor.builder(
                        ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "effects/sky_clouds"), RenderPhase.AFTER_WEATHER)
                .priority(499).build(), renderer::renderSky);
        pipeline = registrar.effects(RenderPipelineDescriptor.builder(
                        ResourceLocation.fromNamespaceAndPath(Lattice.MODID, "effects/cumulonimbus"), RenderPhase.AFTER_WEATHER)
                .priority(500).build(), true, renderer);
    }

    /**
     * Spawns an explicit cumulonimbus volume.
     *
     * @param cloud cloud effect to spawn
     * @return managed cloud effect handle
     */
    public static synchronized EffectHandle<CumulonimbusCloud> spawn(CumulonimbusCloud cloud) {
        if (pipeline == null || !pipeline.isActive()) throw new IllegalStateException("Cloud pipeline has not been registered");
        return pipeline.spawn(cloud);
    }
    /**
     * Reports whether the optional client-wide cloud mode is enabled.
     *
     * @return {@code true} when vanilla clouds are hidden and the cloud field is active
     */
    public static boolean isEnabled() { return enabled; }
    /**
     * Enables or disables the optional client-wide cloud mode.
     *
     * @param value whether cloud mode should be enabled
     */
    public static void setEnabled(boolean value) {
        if (value) CloudVolumeRenderer.prepareNoise();
        enabled = value;
    }
    /**
     * Reports whether the continuous sky cloud field is enabled.
     *
     * @return {@code true} when the sky field is enabled
     */
    public static boolean isSkyEnabled() { return skyEnabled; }
    /**
     * Enables or disables the continuous sky cloud field.
     *
     * @param value whether the sky cloud field should be enabled
     */
    public static void setSkyEnabled(boolean value) { skyEnabled = value; }
    /**
     * Returns the current sky cloud field.
     *
     * @return sky cloud field
     */
    public static synchronized SkyCloudField sky() { return sky; }
    /**
     * Advances the sky cloud field after a client tick.
     *
     * @param event client tick event
     */
    @SubscribeEvent public static synchronized void tick(ClientTickEvent.Post event) {
        var minecraft = Minecraft.getInstance();
        if (minecraft.level != previousLevel) {
            sky = new SkyCloudField(sky.settings()); previousLevel = minecraft.level;
        }
        if (enabled && skyEnabled && minecraft.level != null && !minecraft.isPaused()) sky.tick(.05);
    }
    /**
     * Resets cloud mode after leaving a client world.
     *
     * @param event client logout event
     */
    @SubscribeEvent public static void disconnected(ClientPlayerNetworkEvent.LoggingOut event) {
        setEnabled(false); skyEnabled = true;
    }
    /** Removes all explicit cloud volumes. */
    public static synchronized void clear() { if (pipeline != null) pipeline.clear(); }
    /**
     * Returns the number of visible explicit cloud volumes.
     *
     * @return visible explicit volume count
     */
    public static synchronized int visibleCount() { return !enabled || pipeline == null ? 0 : pipeline.lastVisibleCount(); }
    /** Shuts down the cloud pipelines and renderer. */
    public static synchronized void shutdown() {
        enabled = false;
        if (skyPipeline != null) { skyPipeline.close(); skyPipeline = null; }
        if (pipeline != null) { pipeline.close(); pipeline = null; }
        if (renderer != null) { renderer.close(); renderer = null; }
    }
}

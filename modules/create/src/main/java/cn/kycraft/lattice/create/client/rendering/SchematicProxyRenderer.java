package cn.kycraft.lattice.create.client.rendering;

import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelBlockEntity;
import cn.kycraft.lattice.rendering.models.mc.proxies.ProxyModelPreview;
import cn.kycraft.lattice.rendering.models.mc.scene.MinecraftModelSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Renders non-ticking proxy blocks at Create's schematic placement, without registering a world renderer. */
public final class SchematicProxyRenderer implements BlockEntityRenderer<ProxyModelBlockEntity> {
    /** Shared by the schematic's mirrored and rotated views for the current client level. */
    public static final SchematicProxyRenderer INSTANCE = new SchematicProxyRenderer();

    private final ProxyModelPreview models = ProxyModelPreview.forWorld();

    private SchematicProxyRenderer() {}

    @Override
    public void render(ProxyModelBlockEntity entity, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int light, int overlay) {
        models.render(entity, new MinecraftModelSource.Context(pose, buffers, RenderSystem.getProjectionMatrix(),
                partialTick, light, RenderSystem.getModelViewMatrix()));
    }

    /** Releases preview resources when the owning client level goes away. */
    public void levelUnloaded(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) models.close();
    }
}

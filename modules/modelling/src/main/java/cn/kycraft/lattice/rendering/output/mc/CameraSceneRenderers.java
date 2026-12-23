package cn.kycraft.lattice.rendering.output.mc;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.block.BlockRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.ItemRenderer;

/** Mutable dispatchers belong to a camera even when immutable model/atlas assets are shared. */
public final class CameraSceneRenderers {
    private static final ThreadLocal<CameraSceneRenderers> ACTIVE = new ThreadLocal<>();
    /** Block-entity renderer dispatcher for this camera. */
    public final BlockEntityRenderDispatcher blockEntities;
    /** Built-in block-entity and item renderer for this camera. */
    public final BlockEntityWithoutLevelRenderer builtinEntities;
    /** Block renderer for this camera. */
    public final BlockRenderDispatcher blocks;
    /** Item renderer for this camera. */
    public final ItemRenderer items;
    /** Entity renderer dispatcher for this camera. */
    public final EntityRenderDispatcher entities;
    CameraSceneRenderers(CameraAssets assets) {
        Minecraft mc = Minecraft.getInstance();
        blockEntities = new BlockEntityRenderDispatcher(mc.font, assets.entityModels, this::blocks, this::items, this::entities);
        builtinEntities = new BlockEntityWithoutLevelRenderer(blockEntities, assets.entityModels);
        blocks = new BlockRenderDispatcher(assets.models.getBlockModelShaper(), builtinEntities, mc.getBlockColors());
        items = new ItemRenderer(mc, assets.textures, assets.models, mc.getItemColors(), builtinEntities);
        entities = new EntityRenderDispatcher(mc, assets.textures, items, blocks, mc.font, mc.options, assets.entityModels);
        try (var ignored = assets.enter(); var scene = enter()) {
            builtinEntities.onResourceManagerReload(assets.resources);
            blocks.onResourceManagerReload(assets.resources);
            items.onResourceManagerReload(assets.resources);
            entities.onResourceManagerReload(assets.resources);
            blockEntities.onResourceManagerReload(assets.resources);
        }
    }
    private BlockRenderDispatcher blocks() { return blocks; }
    private ItemRenderer items() { return items; }
    private EntityRenderDispatcher entities() { return entities; }
    /**
     * Returns renderers active on the current thread.
     *
     * @return active renderers, or {@code null} when none are active
     */
    public static CameraSceneRenderers current() { return ACTIVE.get(); }
    /**
     * Creates a scope activating these renderers on the current thread.
     *
     * @return activation scope
     */
    public Scope enter() { return use(this); }
    /**
     * Activates camera renderers on the current thread.
     *
     * @param renderers renderers to activate, or {@code null} to clear the active set
     * @return scope restoring the previous active set
     */
    public static Scope use(CameraSceneRenderers renderers) { return new Scope(renderers); }
    /** Thread-local activation scope for camera renderers. */
    public static final class Scope implements AutoCloseable {
        private final CameraSceneRenderers previous = ACTIVE.get();
        private Scope(CameraSceneRenderers renderers) { if (renderers == null) ACTIVE.remove(); else ACTIVE.set(renderers); }
        @Override public void close() { if (previous == null) ACTIVE.remove(); else ACTIVE.set(previous); }
    }
}

package cn.kycraft.lattice.rendering.output.mc;

import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import java.lang.reflect.Field;
import net.caffeinemc.mods.sodium.client.gl.arena.GlBufferSegment;
import net.caffeinemc.mods.sodium.client.render.SodiumWorldRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionFlags;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.world.LevelRendererExtension;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

/** Render-thread bridge from a camera's level renderer to its optional Sodium terrain cache. */
public final class SodiumTerrainMesh {
    private SodiumTerrainMesh() {}

    /**
     * Checks the section of a known nonempty block, independently of frustum visibility.
     * Call on the render thread with the level belonging to this particular renderer.
     *
     * @param renderer the camera's LevelRenderer
     * @param level the camera's current client world
     * @param block world block coordinates
     * @return true only for uploaded geometry still owned by this camera's section
     */
    public static boolean hasMesh(Object renderer, ClientLevel level, BlockPos block) {
        if (renderer == null || level == null || block == null) return false;
        try {
            if (!(renderer instanceof LevelRendererExtension extension)) return false;
            Lookup lookup = Access.LOOKUP;
            if (lookup == null) return false;
            int x = block.getX() >> 4;
            int y = block.getY() >> 4;
            int z = block.getZ() >> 4;
            Object candidate = lookup.section(extension.sodium$getWorldRenderer(), level, SectionPos.asLong(x, y, z));
            if (!(candidate instanceof RenderSection section) || section.isDisposed() || !section.isBuilt()
                    || section.getChunkX() != x || section.getChunkY() != y || section.getChunkZ() != z
                    || !uploaded(section.getFlags(), section.getLastUploadFrame())) return false;
            RenderRegion region = section.getRegion();
            int slot = section.getSectionIndex();
            if (region == null || region.getSection(slot) != section || region.getResources() == null) return false;

            // Region buffers are shared. Check this slot in the same passes as Sodium's uploader,
            // without dereferencing native mesh data or creating storage.
            for (TerrainRenderPass pass : DefaultTerrainRenderPasses.ALL) {
                Object allocation = lookup.allocation(region.getStorage(pass), slot);
                if (allocation instanceof GlBufferSegment segment && segment.getLength() > 0) return true;
            }
            return false;
        } catch (IllegalAccessException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    // Sodium also marks EMPTY and entity-only sections built. A geometry pass is
    // published after uploadResults, and the initial upload frame is -1.
    static boolean uploaded(int flags, int frame) {
        return frame >= 0 && (flags & (1 << RenderSectionFlags.HAS_BLOCK_GEOMETRY)) != 0;
    }

    private static final class Access {
        static final Lookup LOOKUP = Lookup.find(SodiumWorldRenderer.class, SectionRenderDataStorage.class);
    }

    // Cache only field access. Reloads replace the manager, and detached cameras
    // may target another level even at identical section coordinates.
    record Lookup(Field manager, Field level, Field sections, Field vertices) {
        static Lookup find(Class<?> renderer, Class<?> storage) {
            try {
                Field manager = renderer.getDeclaredField("renderSectionManager");
                Class<?> type = manager.getType();
                Field level = type.getDeclaredField("level");
                Field sections = type.getDeclaredField("sectionByPosition");
                Field vertices = storage.getDeclaredField("vertexAllocations");
                if (manager.trySetAccessible() && level.trySetAccessible() && sections.trySetAccessible()
                        && vertices.trySetAccessible()) return new Lookup(manager, level, sections, vertices);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                // Unsupported Sodium layout.
            }
            return null;
        }

        Object section(Object renderer, Object expectedLevel, long position) throws IllegalAccessException {
            if (renderer == null) return null;
            Object current = manager.get(renderer);
            if (current == null || level.get(current) != expectedLevel) return null;
            return sections.get(current) instanceof Long2ReferenceMap<?> map ? map.get(position) : null;
        }

        Object allocation(Object storage, int slot) throws IllegalAccessException {
            if (storage == null || !(vertices.get(storage) instanceof Object[] slots)) return null;
            return slot >= 0 && slot < slots.length ? slots[slot] : null;
        }
    }
}

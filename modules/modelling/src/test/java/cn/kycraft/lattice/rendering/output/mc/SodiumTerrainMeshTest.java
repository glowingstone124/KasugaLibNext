package cn.kycraft.lattice.rendering.output.mc;

import it.unimi.dsi.fastutil.longs.Long2ReferenceOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SodiumTerrainMeshTest {
    // Match Sodium's private lookup layout without putting the optional mod on the test classpath.
    private static final class Renderer {
        private Manager renderSectionManager;
    }

    private static final class Manager {
        private final Object level;
        private final Long2ReferenceOpenHashMap<Object> sectionByPosition = new Long2ReferenceOpenHashMap<>();

        Manager(Object level) {
            this.level = level;
        }
    }

    private static final class Storage {
        private final Object[] vertexAllocations = new Object[4];
    }

    @Test
    void emptyAndEntityOnlyBuildsDoNotCompleteTheHandoff() {
        // RenderSectionFlags in Sodium 0.6 and 0.8: geometry, block entities, animated sprites.
        int geometry = 1, entities = 2, sprites = 4;
        assertFalse(SodiumTerrainMesh.uploaded(0, 9));
        assertFalse(SodiumTerrainMesh.uploaded(entities | sprites, 9));
        assertFalse(SodiumTerrainMesh.uploaded(geometry, -1));
        assertTrue(SodiumTerrainMesh.uploaded(geometry, 0));
        assertTrue(SodiumTerrainMesh.uploaded(geometry | entities, 9));
    }

    @Test
    void missingOrUninitializedStorageReturnsNoSection() throws IllegalAccessException {
        assertNull(SodiumTerrainMesh.Lookup.find(Object.class, Storage.class));
        assertNull(SodiumTerrainMesh.Lookup.find(Renderer.class, Object.class));
        assertFalse(SodiumTerrainMesh.hasMesh(new Object(), null, BlockPos.ZERO));
        SodiumTerrainMesh.Lookup lookup = SodiumTerrainMesh.Lookup.find(Renderer.class, Storage.class);
        assertNotNull(lookup);
        Object level = new Object();
        assertNull(lookup.section(null, level, 0));
        assertNull(lookup.section(new Renderer(), level, 0));
    }

    @Test
    void sharedRegionRequiresLiveVerticesInTheTargetSlot() throws IllegalAccessException {
        SodiumTerrainMesh.Lookup lookup = SodiumTerrainMesh.Lookup.find(Renderer.class, Storage.class);
        assertNotNull(lookup);
        Storage storage = new Storage();
        storage.vertexAllocations[1] = new Object();
        assertNull(lookup.allocation(null, 2));
        assertNull(lookup.allocation(storage, -1));
        assertNull(lookup.allocation(storage, 4));
        assertNull(lookup.allocation(storage, 2));
        Object vertices = new Object();
        storage.vertexAllocations[2] = vertices;
        assertSame(vertices, lookup.allocation(storage, 2));
        storage.vertexAllocations[2] = null;
        assertNull(lookup.allocation(storage, 2));
    }

    @Test
    void lookupFollowsTheCameraAndCurrentManagerAcrossReloads() throws IllegalAccessException {
        SodiumTerrainMesh.Lookup lookup = SodiumTerrainMesh.Lookup.find(Renderer.class, Storage.class);
        assertNotNull(lookup);
        Renderer main = new Renderer();
        Renderer detached = new Renderer();
        Object level = new Object();
        long key = SectionPos.asLong(-3, -1, 2);
        Object a = new Object();
        Object b = new Object();
        main.renderSectionManager = new Manager(level);
        main.renderSectionManager.sectionByPosition.put(key, a);
        detached.renderSectionManager = new Manager(level);
        detached.renderSectionManager.sectionByPosition.put(key, b);
        assertSame(a, lookup.section(main, level, key));
        assertSame(b, lookup.section(detached, level, key));
        assertNull(lookup.section(main, level, SectionPos.asLong(-3, 0, 2)));

        Object destination = new Object();
        assertNull(lookup.section(main, destination, key));
        main.renderSectionManager = new Manager(destination);
        assertNull(lookup.section(main, destination, key));
        main.renderSectionManager.sectionByPosition.put(key, b);
        assertSame(b, lookup.section(main, destination, key));
        assertNull(lookup.section(main, level, key));
        main.renderSectionManager = null;
        assertNull(lookup.section(main, destination, key));
    }
}

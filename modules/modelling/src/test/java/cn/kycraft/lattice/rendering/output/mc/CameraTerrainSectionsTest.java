package cn.kycraft.lattice.rendering.output.mc;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class CameraTerrainSectionsTest {
    @Test
    void invalidationOnlyRendererDoesNotClaimAReplacementMesh() {
        List<Long> invalidated = new ArrayList<>();
        CameraTerrainSections renderer = invalidated::add;
        renderer.lattice$invalidateTerrainSection(42L);

        assertFalse(renderer.lattice$hasTerrainMesh(BlockPos.ZERO));
        assertFalse(renderer.lattice$canRetainTerrain());
        try (TerrainMeshSnapshot snapshot = renderer.lattice$retainTerrain(section -> true, 16)) {
            assertEquals(0, snapshot.sections());
        }
        assertEquals(List.of(42L), invalidated);
    }
}

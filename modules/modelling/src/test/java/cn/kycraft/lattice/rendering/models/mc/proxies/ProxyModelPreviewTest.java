package cn.kycraft.lattice.rendering.models.mc.proxies;

import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ProxyModelPreviewTest {
    private static final ResourceLocation MODEL = ResourceLocation.parse("test:models/door.bbmodel");

    @Test
    void localPartsShareTheBlockOriginButNotEachOthersTransform() {
        PoseStack pose = new PoseStack();
        pose.translate(11, 4, -2);
        Matrix4f original = new Matrix4f(pose.last().pose());
        List<Vector3f> positions = new ArrayList<>();
        ProxyModelPreview.renderParts(group("door"), 90f, pose,
                part -> positions.add(pose.last().pose().getTranslation(new Vector3f())));

        assertEquals(2, positions.size());
        assertTrue(positions.get(0).equals(new Vector3f(12.5f, 4.25f, -1.5f), 1e-5f));
        assertTrue(positions.get(1).equals(new Vector3f(11.5f, 5.25f, -1.5f), 1e-5f));
        assertTrue(pose.clear());
        assertEquals(original, pose.last().pose());
    }

    @Test
    void failedPartRestoresTheCallersPose() {
        PoseStack pose = new PoseStack();
        assertThrows(IllegalStateException.class, () ->
                ProxyModelPreview.renderParts(group("door"), 90f, pose, part -> {
                    throw new IllegalStateException("draw failed");
                }));
        assertTrue(pose.clear());
        assertEquals(new Matrix4f(), pose.last().pose());
    }

    @Test
    @Tag("minecraft-resource-integration")
    void capturedStateAndFacingChooseThePreviewWithoutStartingOrMovingAWorldHost() {
        CompiledModelGroup open = group("open");
        ProxyModelSelection selection = new ProxyModelSelection(group("closed"), Map.of("open", open),
                List.of(new ProxyModelSelection.Rule("open", Map.of("true", open))));
        BlockState state = Blocks.OAK_DOOR.defaultBlockState().setValue(BlockStateProperties.OPEN, true)
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
        ProxyModelBlockEntity entity = new ProxyModelBlockEntity(null, new BlockPos(30, 20, 40), state,
                selection, 5f, Map.of("south", 90f)) {
            @Override public boolean isValidBlockState(BlockState ignored) { return true; }
        };
        entity.bindVisualHost(ResourceLocation.parse("test:host"), new Transform().translate(500f, 0f, 0f));
        PoseStack pose = new PoseStack();
        List<CompiledModelPart> parts = new ArrayList<>();
        ProxyModelPreview.renderParts(entity, pose, part -> {
            if (parts.isEmpty()) {
                Vector3f position = pose.last().pose().getTranslation(new Vector3f());
                assertTrue(position.equals(new Vector3f(1.5f, 0.25f, 0.5f), 1e-5f));
            }
            parts.add(part);
        });

        assertEquals(open.parts(), parts);
        assertNull(entity.proxySession());
        assertEquals(500f, entity.visualHostTransform().getPosition().x);
        entity.releaseVisualHost();
    }

    private static CompiledModelGroup group(String id) {
        return new CompiledModelGroup(id, 0.25f, List.of(
                new CompiledModelPart("panel", MODEL, id, new Transform().translate(0f, 0f, -1f)),
                new CompiledModelPart("trim", MODEL, null, new Transform().translate(0f, 1f, 0f))));
    }
}

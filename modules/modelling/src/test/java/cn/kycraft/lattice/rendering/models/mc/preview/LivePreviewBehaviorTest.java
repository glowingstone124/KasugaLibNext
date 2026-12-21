package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope.LogicalStepPolicy;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyAttachToken;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyCommandPort;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyComposition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyControllerPort;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyDefinition;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyKey;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyRuntime;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxySession;
import cn.kycraft.lattice.rendering.models.uml.dynamic.proxy.ProxyVisualPort;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LivePreviewBehaviorTest {
    @Test
    void permissionRejectionMatchesGateSemantics() {
        assertEquals(LocalPreviewGate.MULTIPLAYER_DISABLED_MESSAGE,
                LivePreviewServer.permissionRejection(false, true, true));
        assertEquals(LocalPreviewGate.MULTIPLAYER_DISABLED_MESSAGE,
                LivePreviewServer.permissionRejection(false, false, false));
        assertEquals(LocalPreviewGate.EDIT_PERMISSION_MESSAGE,
                LivePreviewServer.permissionRejection(true, false, true));
        assertEquals(LocalPreviewGate.EDIT_PERMISSION_MESSAGE,
                LivePreviewServer.permissionRejection(true, true, false));
        assertNull(LivePreviewServer.permissionRejection(true, true, true));
    }

    @Test
    void validatesModelIdsRadiiAndDerivedMetadata() {
        assertTrue(LivePreviewServer.validModelId(ResourceLocation.parse("lattice_live:models/dfh2_cab.bbmodel")));
        assertTrue(LivePreviewServer.validModelId(ResourceLocation.parse("example:models/legacy_block.json")));
        assertFalse(LivePreviewServer.validModelId(ResourceLocation.parse("lattice_live:models/custom.obj")));
        assertFalse(LivePreviewServer.validModelId(ResourceLocation.parse("lattice_live:models/../escape.bbmodel")));
        assertFalse(LivePreviewServer.validModelId(ResourceLocation.parse("lattice_live:/models/rooted.bbmodel")));

        assertFalse(LivePreviewServer.validClearRadius(-1));
        assertFalse(LivePreviewServer.validClearRadius(0));
        assertTrue(LivePreviewServer.validClearRadius(1));
        assertTrue(LivePreviewServer.validClearRadius(64));
        assertFalse(LivePreviewServer.validClearRadius(65));
        assertTrue(LivePreviewServer.clearRadiusMessage().contains("1–64"));

        assertEquals(1, LivePreviewServer.clampRemoveRadius(-5));
        assertEquals(1, LivePreviewServer.clampRemoveRadius(0));
        assertEquals(16, LivePreviewServer.clampRemoveRadius(16));
        assertEquals(32, LivePreviewServer.clampRemoveRadius(32));
        assertEquals(32, LivePreviewServer.clampRemoveRadius(99));

        assertEquals("dfh2_cab",
                LivePreviewServer.displayNameFor(ResourceLocation.parse("lattice_live:models/dfh2_cab.bbmodel")));
        assertEquals("legacy_block",
                LivePreviewServer.displayNameFor(ResourceLocation.parse("example:legacy_block.json")));
        assertEquals("default", LivePreviewServer.inferSource(
                LivePreviewBlockEntity.DEFAULT_MODEL, "preview"));
        assertEquals("named", LivePreviewServer.inferSource(
                ResourceLocation.parse("lattice_live:models/dfh2_cab.bbmodel"), "dfh2_cab"));
        assertEquals("manual", LivePreviewServer.inferSource(
                ResourceLocation.parse("example:models/custom.bbmodel"), "custom"));

        assertEquals(32, new PreviewClearPayload(0).radius());
        assertEquals(65, new PreviewClearPayload(65).radius());
        assertEquals(16, new PreviewRemovePayload(null, 0).radius());
        assertEquals(64, new PreviewRemovePayload(new BlockPos(1, 2, 3), 64).radius());
    }

    @Test
    void clientCommandGuardRefusesGatedRootsOnlyOutsideLocalSingleplayer() {
        assertNull(LocalPreviewGate.commandRejection("/lattice_models live start", true));
        assertNull(LocalPreviewGate.commandRejection("say hello", false));
        assertEquals(LocalPreviewGate.MULTIPLAYER_SYNC_DISABLED_MESSAGE,
                LocalPreviewGate.commandRejection("/lattice_models live start", false));
        assertEquals(LocalPreviewGate.MULTIPLAYER_PREVIEW_DISABLED_MESSAGE,
                LocalPreviewGate.commandRejection("  /lattice_preview place dfh2_cab", false));

        List<String> refusals = new ArrayList<>();
        assertTrue(LivePreviewCommands.guardClientCommand("/lattice_models live start", false, refusals::add));
        assertTrue(LivePreviewCommands.guardClientCommand("lattice_preview remove", false, refusals::add));
        assertFalse(LivePreviewCommands.guardClientCommand("/lattice_preview place dfh2_cab", true, refusals::add));
        assertFalse(LivePreviewCommands.guardClientCommand("/lattice_proxy list", false, refusals::add));
        assertFalse(LivePreviewCommands.guardClientCommand("say hello", false, refusals::add));
        assertEquals(List.of(
                LocalPreviewGate.MULTIPLAYER_SYNC_DISABLED_MESSAGE,
                LocalPreviewGate.MULTIPLAYER_PREVIEW_DISABLED_MESSAGE), refusals);
    }

    @Test
    void previewEntityBindingRoundTripsAndClosesClientSessionOnModelSwitch() {
        TestPreviewEntity entity = new TestPreviewEntity();
        assertEquals(LivePreviewBlockEntity.DEFAULT_MODEL, entity.model());
        assertEquals(LivePreviewBlockEntity.DEFAULT_DISPLAY_NAME, entity.displayName());
        assertNull(entity.source());
        assertEquals(0f, entity.yawOffset());

        ResourceLocation custom = ResourceLocation.parse("lattice_live:models/dfh2_cab.bbmodel");
        entity.setModel(custom, "dfh2_cab", "named");
        entity.setYawOffset(15.0f);
        assertEquals(custom, entity.model());
        assertEquals("dfh2_cab", entity.displayName());
        assertEquals("named", entity.source());
        assertEquals(15.0f, entity.yawOffset());
        assertThrows(IllegalArgumentException.class, () -> entity.setYawOffset(Float.NaN));

        CompoundTag tag = new CompoundTag();
        entity.saveAdditional(tag, null);
        assertEquals(custom.toString(), tag.getString(LivePreviewBlockEntity.TAG_MODEL));
        assertEquals("dfh2_cab", tag.getString(LivePreviewBlockEntity.TAG_DISPLAY_NAME));
        assertEquals(15.0f, tag.getFloat(LivePreviewBlockEntity.TAG_YAW_OFFSET));
        assertEquals("named", tag.getString(LivePreviewBlockEntity.TAG_SOURCE));

        TestPreviewEntity restored = new TestPreviewEntity();
        restored.loadAdditional(tag, null);
        assertEquals(custom, restored.model());
        assertEquals("dfh2_cab", restored.displayName());
        assertEquals(15.0f, restored.yawOffset());
        assertEquals("named", restored.source());

        CompoundTag malformed = new CompoundTag();
        malformed.putString(LivePreviewBlockEntity.TAG_MODEL, "not a valid id!!");
        malformed.putFloat(LivePreviewBlockEntity.TAG_YAW_OFFSET, Float.NaN);
        TestPreviewEntity fallback = new TestPreviewEntity();
        fallback.loadAdditional(malformed, null);
        assertEquals(LivePreviewBlockEntity.DEFAULT_MODEL, fallback.model());
        assertEquals(LivePreviewBlockEntity.DEFAULT_DISPLAY_NAME, fallback.displayName());
        assertEquals(0f, fallback.yawOffset());
        assertNull(fallback.source());

        ProxySession<String, String, String, String, String> session = newSession("switch");
        entity.proxySession(session);
        entity.reportModelMounted(true);
        assertTrue(entity.isModelMounted());

        entity.setModel(ResourceLocation.parse("lattice_live:models/second.bbmodel"), "second", "named");
        entity.handleBindingChanged(true);

        assertTrue(session.isClosed());
        assertNull(entity.proxySession());
        assertFalse(entity.isModelMounted());
    }

    @Test
    void previewEntityCleanupClosesSessionAndRejectsDuplicateSessions() {
        TestPreviewEntity entity = new TestPreviewEntity();
        ProxySession<String, String, String, String, String> first = newSession("first");
        ProxySession<String, String, String, String, String> second = newSession("second");
        entity.proxySession(first);
        assertThrows(IllegalStateException.class, () -> entity.proxySession(second));
        second.close();

        entity.reportModelMounted(true);
        entity.setRemoved();
        assertTrue(first.isClosed());
        assertNull(entity.proxySession());
        assertFalse(entity.isModelMounted());
        assertTrue(entity.isRemoved());

        ProxySession<String, String, String, String, String> third = newSession("third");
        entity.proxySession(third);
        entity.reportModelMounted(true);
        entity.onChunkUnloaded();
        assertTrue(third.isClosed());
        assertNull(entity.proxySession());
        assertFalse(entity.isModelMounted());
    }

    private static ProxySession<String, String, String, String, String> newSession(String path) {
        ProxyRuntime runtime = new ProxyRuntime();
        ProxyKey<String> key = ProxyKey.blockEntity("preview-behavior-test", path);
        ProxyDefinition<String, String, String, String, String> definition = new ProxyDefinition<>(key,
                element -> ProxyComposition.of(
                        LogicalStepPolicy.fixed(0.05, 5),
                        ignored -> "input",
                        ProxyControllerPort.none(),
                        (ignored, output) -> {
                        },
                        ProxyCommandPort.none(),
                        ProxyVisualPort.none(),
                        List.of()));
        runtime.register(definition);
        return runtime.attach(definition, "host", ProxyAttachToken.random()).orElseThrow();
    }

    private static final class TestPreviewEntity extends LivePreviewBlockEntity {
        private TestPreviewEntity() {
            super(null, new BlockPos(0, 0, 0), null);
        }

        @Override
        public boolean isValidBlockState(BlockState state) {
            return true;
        }
    }
}

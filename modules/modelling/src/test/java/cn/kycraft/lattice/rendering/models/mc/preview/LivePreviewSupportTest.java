package cn.kycraft.lattice.rendering.models.mc.preview;

import cn.kycraft.lattice.rendering.models.mc.component.LiveModelSync;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.StringReader;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LivePreviewSupportTest {
    @AfterEach
    void clearIndex() {
        LivePreviewIndex.clear();
    }

    @Test
    void localSingleplayerAndEditPermissionMatrices() {
        assertFalse(LocalPreviewGate.isLocalSingleplayer(false, false, false));
        assertFalse(LocalPreviewGate.isLocalSingleplayer(true, false, false));
        assertFalse(LocalPreviewGate.isLocalSingleplayer(true, true, true), "LAN-published world is multiplayer");
        assertTrue(LocalPreviewGate.isLocalSingleplayer(true, true, false));

        assertFalse(LocalPreviewGate.isLocalSingleplayerServer(false, false), "dedicated/remote server is rejected");
        assertFalse(LocalPreviewGate.isLocalSingleplayerServer(false, true), "dedicated server reports published");
        assertFalse(LocalPreviewGate.isLocalSingleplayerServer(true, true), "published integrated server is rejected");
        assertTrue(LocalPreviewGate.isLocalSingleplayerServer(true, false));

        assertTrue(LocalPreviewGate.canEditPreview(true, true, true));
        assertFalse(LocalPreviewGate.canEditPreview(true, false, true), "survival/non-creative is rejected");
        assertFalse(LocalPreviewGate.canEditPreview(true, true, false), "allowCommands=false is rejected");
        assertFalse(LocalPreviewGate.canEditPreview(false, true, true), "multiplayer server is rejected");
    }

    @Test
    void identifiesGuardedClientCommandRoots() {
        assertEquals("lattice_models", LocalPreviewGate.guardedRoot("lattice_models live start"));
        assertEquals("lattice_models", LocalPreviewGate.guardedRoot("/lattice_models live start 48721"));
        assertEquals("lattice_preview", LocalPreviewGate.guardedRoot("  /lattice_preview place dfh2_cab"));
        assertNull(LocalPreviewGate.guardedRoot("lattice_proxy list"));
        assertNull(LocalPreviewGate.guardedRoot("/say lattice_preview"));
        assertNull(LocalPreviewGate.guardedRoot(""));
        assertTrue(LocalPreviewGate.MULTIPLAYER_SYNC_DISABLED_MESSAGE.contains("多人模式"));
        assertTrue(LocalPreviewGate.MULTIPLAYER_PREVIEW_DISABLED_MESSAGE.contains("多人模式"));
        assertTrue(LocalPreviewGate.EDIT_PERMISSION_MESSAGE.contains("创造模式"));
        assertTrue(LocalPreviewGate.EDIT_PERMISSION_MESSAGE.contains("允许命令"));
    }

    @Test
    void resolvesDefaultNamedAndFullResourceIds() {
        LivePreviewIndex.ResolvedModel defaultModel = LivePreviewIndex.resolve(null);
        assertEquals(ResourceLocation.parse("lattice_live:models/preview.bbmodel"), defaultModel.model());
        assertEquals("preview", defaultModel.displayName());
        assertNull(defaultModel.projectName());

        LivePreviewIndex.ResolvedModel named = LivePreviewIndex.resolve("DFH2_Cab");
        assertEquals(ResourceLocation.parse("lattice_live:models/dfh2_cab.bbmodel"), named.model());
        assertEquals("dfh2_cab", named.displayName());
        assertEquals("dfh2_cab", named.projectName());

        LivePreviewIndex.ResolvedModel reservedPreview = LivePreviewIndex.resolve("preview");
        assertEquals(ResourceLocation.parse("lattice_live:models/preview_project.bbmodel"), reservedPreview.model());
        LivePreviewIndex.ResolvedModel reservedProxy = LivePreviewIndex.resolve("model_proxy");
        assertEquals(ResourceLocation.parse("lattice_live:models/model_proxy_project.bbmodel"), reservedProxy.model());

        LivePreviewIndex.ResolvedModel full = LivePreviewIndex.resolve("example:models/custom.bbmodel");
        assertEquals(ResourceLocation.parse("example:models/custom.bbmodel"), full.model());
        assertEquals("custom", full.displayName());
        assertNull(full.projectName());

        LivePreviewIndex.ResolvedModel json = LivePreviewIndex.resolve("example:models/legacy_block.json");
        assertEquals(ResourceLocation.parse("example:models/legacy_block.json"), json.model());
        assertEquals("legacy_block", json.displayName());

        assertThrows(IllegalArgumentException.class, () -> LivePreviewIndex.resolve("example:models/model.obj"));
        assertThrows(IllegalArgumentException.class, () -> LivePreviewIndex.resolve("bad id:models/x.bbmodel"));
        assertThrows(IllegalArgumentException.class, () -> LivePreviewIndex.resolve("中文工程"));
        assertThrows(IllegalArgumentException.class, () -> LivePreviewIndex.resolve("bad/name"));
        assertThrows(IllegalArgumentException.class, () -> LivePreviewIndex.resolve("example:models/../escape.bbmodel"));
    }

    @Test
    void indexCollectsSortedUniqueProjectNamesAndExcludesPreview() {
        LivePreviewIndex.update(List.of(
                "lattice_live:models/zeta.bbmodel",
                "models/alpha.bbmodel",
                "lattice_live:models/preview.bbmodel",
                "lattice_live:models/alpha.bbmodel",
                "other:models/ignored.bbmodel",
                "lattice_live:models/not_a_model.json",
                "lattice_live:models/nested/skip.bbmodel"
        ));
        assertEquals(List.of("alpha", "zeta"), LivePreviewIndex.projectNames());
        assertEquals(List.of(
                "lattice_live:models/alpha.bbmodel",
                "lattice_live:models/zeta.bbmodel"
        ), LivePreviewIndex.resourceIds());

        assertEquals(List.of("lattice_live:models/dfh2_cab.bbmodel", "models/second.bbmodel"),
                LivePreviewIndex.parseMarkerResources(
                        "{\"version\":1,\"generation\":\"g\",\"resources\":["
                                + "\"lattice_live:models/dfh2_cab.bbmodel\",\"models/second.bbmodel\",3]}"));
        assertTrue(LivePreviewIndex.parseMarkerResources("not-json").isEmpty());
        assertTrue(LivePreviewIndex.parseMarkerResources("{\"version\":1}").isEmpty());

        LivePreviewIndex.update(LivePreviewIndex.parseMarkerResources(
                "{\"resources\":[\"lattice_live:models/marked.bbmodel\"]}"));
        assertEquals(List.of("marked"), LivePreviewIndex.projectNames());

        LivePreviewIndex.clear();
        assertTrue(LivePreviewIndex.projectNames().isEmpty());
        assertTrue(LivePreviewIndex.resourceIds().isEmpty());
    }

    @SuppressWarnings("unchecked")
    @Test
    void clientPreviewCommandPlaceArgumentAcceptsFullResourceId() throws Exception {
        CommandDispatcher<CommandSourceStack> dispatcher = new CommandDispatcher<>();
        RegisterClientCommandsEvent event = new RegisterClientCommandsEvent(dispatcher, null);
        LivePreviewCommands.register(event);
        LiveModelSync.registerCommands(event);
        CommandNode<CommandSourceStack> preview = dispatcher.getRoot().getChild("lattice_preview");
        assertNotNull(preview);
        CommandNode<CommandSourceStack> place = preview.getChild("place");
        assertNotNull(place);
        CommandNode<CommandSourceStack> model = place.getChild("model");
        assertNotNull(model);
        ArgumentCommandNode<CommandSourceStack, String> argument =
                (ArgumentCommandNode<CommandSourceStack, String>) (ArgumentCommandNode<?, ?>) model;
        StringReader unquoted = new StringReader("lattice_live:models/dfh2_cab.bbmodel");
        assertEquals("lattice_live:models/dfh2_cab.bbmodel", argument.getType().parse(unquoted));
        assertEquals(unquoted.getTotalLength(), unquoted.getCursor());

        CommandNode<CommandSourceStack> models = dispatcher.getRoot().getChild("lattice_models");
        assertNotNull(models);
        CommandNode<CommandSourceStack> live = models.getChild("live");
        assertNotNull(live);
        CommandNode<CommandSourceStack> start = live.getChild("start");
        assertNotNull(start);
        assertNotNull(start.getChild("port"));
        assertNotNull(live.getChild("stop"));
        assertNotNull(live.getChild("status"));
        assertEquals(LiveModelSync.DEFAULT_PORT, 48721);
    }

    @Test
    void payloadCodecsRoundTrip() {
        FriendlyByteBuf placeBuffer = new FriendlyByteBuf(Unpooled.buffer());
        PreviewPlacePayload place = new PreviewPlacePayload(
                ResourceLocation.parse("lattice_live:models/dfh2_cab.bbmodel"), "dfh2_cab");
        PreviewPlacePayload.CODEC.encode(placeBuffer, place);
        assertEquals(place, PreviewPlacePayload.CODEC.decode(placeBuffer));

        FriendlyByteBuf removeBuffer = new FriendlyByteBuf(Unpooled.buffer());
        PreviewRemovePayload remove = new PreviewRemovePayload(new BlockPos(12, -4, 300), 16);
        PreviewRemovePayload.CODEC.encode(removeBuffer, remove);
        assertEquals(remove, PreviewRemovePayload.CODEC.decode(removeBuffer));

        FriendlyByteBuf untargetedBuffer = new FriendlyByteBuf(Unpooled.buffer());
        PreviewRemovePayload untargeted = new PreviewRemovePayload(null, 0);
        untargetedBuffer.writeBoolean(false);
        untargetedBuffer.writeVarInt(untargeted.radius());
        untargetedBuffer.readerIndex(0);
        PreviewRemovePayload decoded = PreviewRemovePayload.CODEC.decode(untargetedBuffer);
        assertNull(decoded.pos());
        assertEquals(16, decoded.radius());

        FriendlyByteBuf clearBuffer = new FriendlyByteBuf(Unpooled.buffer());
        PreviewClearPayload clear = new PreviewClearPayload(32);
        PreviewClearPayload.CODEC.encode(clearBuffer, clear);
        assertEquals(clear, PreviewClearPayload.CODEC.decode(clearBuffer));
    }
}

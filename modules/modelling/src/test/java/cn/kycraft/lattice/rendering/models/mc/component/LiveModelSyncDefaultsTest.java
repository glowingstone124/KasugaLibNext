package cn.kycraft.lattice.rendering.models.mc.component;

import cn.kycraft.lattice.core.vfs.VfsPath;
import cn.kycraft.lattice.core.vfs.VfsWriteTransaction;
import cn.kycraft.lattice.rendering.models.mc.preview.LivePreviewIndex;
import cn.kycraft.lattice.rendering.models.mc.typo.bbmodel.KsgBbModelLoader;
import net.minecraft.resources.ResourceLocation;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LiveModelSyncDefaultsTest {
    @Test
    void ensuresDefaultPreviewModelAndManifestPreservingExistingEntries(@TempDir Path tempDir) throws IOException {
        Path root = tempDir.resolve("lattice_live");
        try (var vfs = LiveModelSync.openLiveVfs(root)) {
            try (VfsWriteTransaction tx = vfs.beginTransaction()) {
                tx.putString(LiveModelSync.MODEL_PROXY_PATH,
                        "{\"lattice_live\":[\"models/custom.bbmodel\"],\"other\":[\"models/other.json\"]}");
                tx.commit();
            }

            LiveModelSync.ensurePackDefaults(vfs);
            assertTrue(vfs.isRegularFile(LiveModelSync.DEFAULT_MODEL_PATH));
            assertNotNull(KsgBbModelLoader.loadGeometry(
                    ResourceLocation.parse(LiveModelSync.DEFAULT_MODEL_RESOURCE),
                    LiveModelSync.EMPTY_PREVIEW_BBMODEL));
            JsonObject model = JsonParser.parseString(vfs.readString(LiveModelSync.DEFAULT_MODEL_PATH)).getAsJsonObject();
            assertEquals("5.0", model.getAsJsonObject("meta").get("format_version").getAsString());
            assertTrue(model.getAsJsonArray("elements").isEmpty());
            assertTrue(model.getAsJsonArray("outliner").isEmpty());
            assertTrue(model.getAsJsonArray("textures").isEmpty());

            JsonObject manifest = JsonParser.parseString(vfs.readString(LiveModelSync.MODEL_PROXY_PATH)).getAsJsonObject();
            JsonArray live = manifest.getAsJsonArray("lattice_live");
            assertTrue(contains(live, "models/custom.bbmodel"));
            assertTrue(contains(live, "models/preview.bbmodel"));
            assertTrue(manifest.has("other"));
            assertTrue(contains(manifest.getAsJsonArray("other"), "models/other.json"));

            try (VfsWriteTransaction tx = vfs.beginTransaction()) {
                tx.putString(LiveModelSync.DEFAULT_MODEL_PATH, "{\"custom\":true}");
                tx.putString(LiveModelSync.MODEL_PROXY_PATH, manifest.toString());
                tx.commit();
            }
            LiveModelSync.ensurePackDefaults(vfs);
            assertEquals("{\"custom\":true}", vfs.readString(LiveModelSync.DEFAULT_MODEL_PATH));
            JsonArray after = JsonParser.parseString(vfs.readString(LiveModelSync.MODEL_PROXY_PATH))
                    .getAsJsonObject().getAsJsonArray("lattice_live");
            int previewEntries = 0;
            for (var entry : after) {
                if ("models/preview.bbmodel".equals(entry.getAsString())) {
                    previewEntries++;
                }
            }
            assertEquals(1, previewEntries, "manifest entry should not be duplicated");
            assertTrue(contains(after, "models/custom.bbmodel"));
        }
    }

    @Test
    void createsDefaultManifestWhenMissingOrMalformed(@TempDir Path tempDir) throws IOException {
        try (var vfs = LiveModelSync.openLiveVfs(tempDir.resolve("a"))) {
            LiveModelSync.ensurePackDefaults(vfs);
            JsonObject manifest = JsonParser.parseString(vfs.readString(LiveModelSync.MODEL_PROXY_PATH)).getAsJsonObject();
            assertTrue(contains(manifest.getAsJsonArray("lattice_live"), "models/preview.bbmodel"));
        }
        try (var vfs = LiveModelSync.openLiveVfs(tempDir.resolve("b"))) {
            try (VfsWriteTransaction tx = vfs.beginTransaction()) {
                tx.putString(LiveModelSync.MODEL_PROXY_PATH, "not-json");
                tx.commit();
            }
            LiveModelSync.ensurePackDefaults(vfs);
            JsonObject manifest = JsonParser.parseString(vfs.readString(LiveModelSync.MODEL_PROXY_PATH)).getAsJsonObject();
            assertTrue(contains(manifest.getAsJsonArray("lattice_live"), "models/preview.bbmodel"));
        }
    }

    @Test
    void refreshesPreviewIndexFromFilesAndMarker(@TempDir Path tempDir) throws IOException {
        try (var vfs = LiveModelSync.openLiveVfs(tempDir.resolve("index"))) {
            LiveModelSync.ensurePackDefaults(vfs);
            try (VfsWriteTransaction tx = vfs.beginTransaction()) {
                tx.putString(VfsPath.of("assets/lattice_live/models/dfh2_cab.bbmodel"), "{}");
                tx.putString(LiveModelSync.SYNC_MARKER,
                        "{\"version\":1,\"generation\":\"g1\",\"resource\":\"lattice_live:models/dfh2_cab.bbmodel\","
                                + "\"resources\":[\"lattice_live:models/other.bbmodel\"]}");
                tx.commit();
            }
            LivePreviewIndex.refreshFromVfs(vfs);
            assertEquals(List.of("dfh2_cab", "other"), LivePreviewIndex.projectNames());
            assertEquals("dfh2_cab", LivePreviewIndex.lastPublishedName());
            assertTrue(LivePreviewIndex.resourceIds().contains("lattice_live:models/dfh2_cab.bbmodel"));
            assertFalse(LivePreviewIndex.resourceIds().contains("lattice_live:models/preview.bbmodel"));
            LivePreviewIndex.clear();
        }
    }

    private static boolean contains(JsonArray array, String value) {
        for (var element : array) {
            if (element.isJsonPrimitive() && value.equals(element.getAsString())) {
                return true;
            }
        }
        return false;
    }
}

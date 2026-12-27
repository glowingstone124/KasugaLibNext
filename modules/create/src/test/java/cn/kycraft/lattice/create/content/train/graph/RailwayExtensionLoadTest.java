package cn.kycraft.lattice.create.content.train.graph;

import cn.kycraft.lattice.create.content.train.signal.BoundarySegmentRegistry;
import cn.kycraft.lattice.create.content.train.signal.CustomBoundary;
import cn.kycraft.lattice.create.content.train.signal.CustomTrackSegment;
import com.simibubi.create.content.trains.graph.EdgePointType;
import com.simibubi.create.content.trains.graph.TrackEdge;
import com.simibubi.create.content.trains.graph.TrackNode;
import com.simibubi.create.content.trains.graph.TrackNodeLocation;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.DimensionDataStorage;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.IOUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RailwayExtensionLoadTest {
    private static final ResourceLocation OK = ResourceLocation.parse("present:section");
    private static final ResourceLocation LOST = ResourceLocation.parse("missing:section");
    private static final ResourceLocation PAYLOAD = ResourceLocation.parse("present:payload");
    private static final EdgePointType<CustomBoundary> TYPE = new EdgePointType<>(OK, () -> { throw new AssertionError(); });
    private static final EdgeExtraPayloadType<Note> NOTES =
            new EdgeExtraPayloadType.Builder<>(Note::new, tag -> new Note()).build();

    private record Note() implements EdgeExtraPayload {
        public CompoundTag write() { return new CompoundTag(); }
        public EdgeExtraPayloadType<?> getType() { return NOTES; }
    }

    static {
        BoundarySegmentRegistry.register(OK, TYPE, CustomTrackSegment::new);
        EdgeExtraPayloadRegistry.register(PAYLOAD, NOTES);
    }

    @TempDir Path world;

    private Path store(CompoundTag data, boolean compressed) throws IOException {
        var root = new CompoundTag();
        root.put("data", data);
        var file = Files.createDirectories(world.resolve("data")).resolve(RailwayManager.DATA_NAME + ".dat");
        if (compressed) NbtIo.writeCompressed(root, file);
        else NbtIo.write(root, file);
        return file;
    }

    @Test
    void checkingANewWorldCreatesNoRailwayFiles() throws IOException {
        assertTrue(RailwayLoadWarning.inspect(world).isEmpty());
        assertFalse(Files.exists(world.resolve("data")));
    }

    @Test
    void unreadableSaveCannotBeMistakenForAnEmptyWorld() throws IOException {
        var file = store(new CompoundTag(), true);
        Files.write(file, new byte[]{31, (byte) 139, 8});
        assertThrows(IOException.class, () -> RailwayLoadWarning.inspect(world));
        assertRejectedWithoutOverwrite(file);
    }

    @Test
    void missingTypesAreReportedBeforeLoadAndDoNotReappearOnResave() throws IOException {
        var data = new RailwayData();
        var graph = UUID.randomUUID();
        var keep = UUID.randomUUID();
        var drop = UUID.randomUUID();
        data.createExtraData(graph);
        data.addSegment(LOST, drop, new CustomTrackSegment(drop));
        data.addSegment(OK, keep, new CustomTrackSegment(keep));
        var loc = new TrackEdgeLocation(new TrackNodeLocation(0,0,0).in(Level.OVERWORLD),
                new TrackNodeLocation(10,0,0).in(Level.OVERWORLD));
        var edge = new EdgeExtraData();
        edge.setBoundaryFeature(OK, keep);
        edge.setBoundaryFeature(LOST, drop);
        edge.setPayload(new Note());
        edge.payload.put(ResourceLocation.parse("other:lost"), new Note());
        data.extraData.get(graph).addEdge(loc, edge);

        var original = data.save(new CompoundTag(), null);
        var warning = new RailwayLoadWarning(Map.of("missing:section", 2, "other:lost", 1));
        assertEquals(3, warning.count());
        assertEquals("missing, other", warning.namespaces());
        for (boolean compressed : new boolean[] {true, false}) {
            var file = store(original, compressed);
            var before = Files.readAllBytes(file);
            assertEquals(warning, RailwayLoadWarning.inspect(world).orElseThrow());
            assertArrayEquals(before, Files.readAllBytes(file));
        }
        var restored = RailwayData.load(original, null);
        assertEquals(warning, restored.loadWarning().orElseThrow());
        assertTrue(restored.hasSegment(OK, keep));
        assertFalse(restored.hasSegment(LOST, drop));
        var saved = restored.save(new CompoundTag(), null);
        assertFalse(saved.toString().contains("missing:section"));
        assertFalse(saved.toString().contains("other:lost"));
        var clean = RailwayData.load(saved, null);
        store(saved, true);
        assertTrue(RailwayLoadWarning.inspect(world).isEmpty());
        assertTrue(clean.hasSegment(OK, keep));
        var normal = new Vec3(0, 1, 0);
        var rail = new TrackEdge(new TrackNode(loc.getFirst(), 0, normal),
                new TrackNode(loc.getSecond(), 1, normal), null, null);
        var loadedEdge = clean.extraData.get(graph).getEdgeData(rail);
        assertEquals(keep, loadedEdge.getBoundaryFeature(OK));
        assertEquals(EdgeExtraData.passiveBoundaryGroup, loadedEdge.getBoundaryFeature(LOST));
        assertEquals(new Note(), loadedEdge.getPayloadOptional(PAYLOAD).orElseThrow());
        assertEquals(1, loadedEdge.payload.size());
        assertEquals(0, clean.pruneUnreferencedSegments(java.util.List.of()));
    }

    @Test
    void duplicateRegistrationLeavesTheOriginalConstructorAndTypeIntact() {
        assertThrows(IllegalArgumentException.class, () ->
                BoundarySegmentRegistry.register(LOST, TYPE, CustomTrackSegment::new));
        assertEquals(OK, BoundarySegmentRegistry.getFeatureName(TYPE));
        assertFalse(BoundarySegmentRegistry.hasFeature(LOST));
        assertThrows(IllegalArgumentException.class, () -> BoundarySegmentRegistry.register(OK,
                new EdgePointType<>(OK, () -> null), id -> { throw new AssertionError(); }));
        assertNotNull(BoundarySegmentRegistry.createSegmentByFeatureName(OK, UUID.randomUUID()));
    }

    @Test
    void registeredDecoderFailuresPreserveRawRecordsAcrossSyncAndSave() throws IOException {
        var broken = ResourceLocation.parse("present:incompatible");
        var fail = new java.util.concurrent.atomic.AtomicBoolean(true);
        BoundarySegmentRegistry.register(broken, new EdgePointType<>(broken, () -> null), id ->
                new CustomTrackSegment(id) {
                    @Override public void read(CompoundTag raw) {
                        assertEquals(42, raw.getInt("revision"));
                        raw.remove("revision");
                        if (fail.get()) throw new IllegalArgumentException("unsupported segment");
                    }
                });
        EdgeExtraPayloadRegistry.register(broken, new EdgeExtraPayloadType.Builder<>(Note::new, raw -> {
            assertEquals(42, raw.getInt("revision"));
            raw.remove("revision");
            if (fail.get()) throw new IllegalArgumentException("unsupported payload");
            return new Note();
        }).build());
        var data = new RailwayData();
        var graph = UUID.randomUUID();
        var good = UUID.randomUUID();
        var bad = UUID.randomUUID();
        data.createExtraData(graph);
        data.addSegment(OK, good, new CustomTrackSegment(good));
        data.addSegment(broken, bad, new CustomTrackSegment(bad));
        var edge = new EdgeExtraData();
        edge.payload.put(broken, new Note());
        edge.setPayload(new Note());
        data.extraData.get(graph).addEdge(new TrackEdgeLocation(new TrackNodeLocation(0,0,0).in(Level.OVERWORLD),
                new TrackNodeLocation(10,0,0).in(Level.OVERWORLD)), edge);
        var tag = data.save(new CompoundTag(), null);
        var rows = tag.getCompound("Data");
        for (var row : rows.getList("Segments", 10))
            ((CompoundTag)row).getCompound("Data").putInt("revision", 42);
        var fields = rows.getList("ExtraData",10).getCompound(0).getCompound("Data")
                .getList("EdgeExtraData",10).getCompound(0).getCompound("Data");
        for (var row : fields.getList("Payload", 10))
            ((CompoundTag)row).getCompound("Data").putInt("revision", 42);
        SharedConstants.tryDetectVersion();
        var directory = store(tag, true).getParent().toFile();
        var factory = new SavedData.Factory<>(RailwayData::create, RailwayData::load);
        var storage = new DimensionDataStorage(directory, null, null);
        var restored = storage.computeIfAbsent(factory, RailwayManager.DATA_NAME);
        restored.requireReadable();
        assertEquals(Map.of(broken.toString(), 2), restored.loadWarning().orElseThrow().unavailable());
        assertTrue(restored.hasSegment(OK, good));
        assertFalse(restored.hasSegment(broken, bad));
        restored.syncExtraData(java.util.Set.of(graph));
        storage.save();
        IOUtilities.waitUntilIOWorkerComplete();
        assertFalse(restored.isDirty());
        fail.set(false);
        var retry = new DimensionDataStorage(directory, null, null)
                .computeIfAbsent(factory, RailwayManager.DATA_NAME);
        retry.requireReadable();
        assertTrue(retry.hasSegment(OK, good));
        assertTrue(retry.hasSegment(broken, bad));
        assertTrue(retry.loadWarning().isEmpty());
        var persisted = retry.save(new CompoundTag(), null);
        assertEquals(2, persisted.getList("ResourcePalette", 8).size());
        assertEquals(2, persisted.getCompound("Data").getList("ExtraData", 10).getCompound(0)
                .getCompound("Data").getList("EdgeExtraData", 10).getCompound(0)
                .getCompound("Data").getList("Payload", 10).size());
    }

    @Test
    void structuralFailureCannotFallBackToAnEmptySave() {
        var tag = new CompoundTag();
        var data = new CompoundTag();
        var graphs = new net.minecraft.nbt.ListTag();
        graphs.add(new CompoundTag()); // missing graph UUID
        data.put("ExtraData", graphs);
        tag.put("Data", data);
        var result = RailwayData.load(tag, null);
        assertThrows(IllegalStateException.class, result::requireReadable);
        result.syncExtraData(java.util.Set.of(UUID.randomUUID()));
        assertEquals(tag, result.save(new CompoundTag(), null));
    }

    private void assertRejectedWithoutOverwrite(Path file) throws IOException {
        SharedConstants.tryDetectVersion();
        var before = Files.readAllBytes(file);
        var storage = new DimensionDataStorage(file.getParent().toFile(), null, null);
        assertThrows(IllegalStateException.class, () -> RailwayManager.open(storage, world));
        storage.save();
        IOUtilities.waitUntilIOWorkerComplete();
        assertArrayEquals(before, Files.readAllBytes(file));
    }

    @Test
    void onlyAnAbsentFileAllowsAnEmptyWritableRailway() throws IOException {
        SharedConstants.tryDetectVersion();
        var storage = new DimensionDataStorage(Files.createDirectories(world.resolve("data")).toFile(), null, null);
        var data = RailwayManager.open(storage, world);
        data.syncExtraData(java.util.Set.of(UUID.randomUUID()));
        storage.save();
        IOUtilities.waitUntilIOWorkerComplete();
        assertTrue(Files.exists(RailwayManager.file(world)));
        assertTrue(RailwayLoadWarning.inspect(world).isEmpty());
        assertSame(data, RailwayManager.open(storage, world));
    }

    @Test
    void preflightAndStorageRejectIncorrectContainerAndElementTypes() throws IOException {
        var tag = new RailwayData().save(new CompoundTag(), null);
        var list = new net.minecraft.nbt.ListTag();
        list.add(net.minecraft.nbt.StringTag.valueOf("bad"));
        var invalid = tag.copy();
        invalid.putString("Data", "bad");
        var invalidList = tag.copy();
        invalidList.getCompound("Data").putIntArray("Segments", new int[]{1});
        var wrongRow = tag.copy();
        wrongRow.getCompound("Data").put("ExtraData", list);
        for (var bad : java.util.List.of(invalid, invalidList, wrongRow)) {
            var file = store(bad, true);
            assertThrows(IOException.class, () -> RailwayLoadWarning.inspect(world));
            assertRejectedWithoutOverwrite(file);
            assertEquals(bad, RailwayData.load(bad, null).save(new CompoundTag(), null));
        }
    }
}

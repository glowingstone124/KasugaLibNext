package cn.kycraft.lattice.create.content.train.graph;

import cn.kycraft.lattice.create.content.train.signal.ResourcePalette;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Counts of records with missing types or failed server-side decoders, in stable type ID order. */
public record RailwayLoadWarning(Map<String, Integer> unavailable) {
    /** Snapshots counts for comparison between the world-open check and the actual load. */
    public RailwayLoadWarning {
        unavailable = Collections.unmodifiableMap(new TreeMap<>(unavailable));
    }

    /** Total affected records across sections, edge groups and payloads. */
    public int count() {
        return unavailable.values().stream().mapToInt(Integer::intValue).sum();
    }

    /** Short display list for the world backup screen. Server logs retain full type IDs. */
    public String namespaces() {
        var names = new LinkedHashSet<String>();
        for (var id : unavailable.keySet()) names.add(id.split(":", 2)[0]);
        var display = String.join(", ", names);
        return display.length() > 48 ? display.substring(0, 47) + "…" : display;
    }

    /**
     * Checks the locked world directory without creating saved data or running extension decoders.
     * Run on an I/O worker after registration. An absent file or fully supported world needs no prompt.
     *
     * @throws IOException if an existing railway save cannot be read
     */
    public static Optional<RailwayLoadWarning> inspect(Path world) throws IOException {
        Path file = RailwayManager.file(world);
        if (Files.notExists(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
        CompoundTag root;
        // Match DimensionDataStorage's compressed and raw NBT formats without its file cleanup.
        try (var input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
            input.mark(2);
            boolean gzip = input.readUnsignedShort() == 0x1f8b;
            input.reset();
            root = gzip ? NbtIo.readCompressed(input, NbtAccounter.unlimitedHeap()) : NbtIo.read(input);
        }
        var save = root.getCompound("data");
        CompoundTag data;
        try {
            data = RailwayData.checkedData(save);
        } catch (IllegalArgumentException failure) {
            throw new IOException("Invalid railway data in " + file, failure);
        }
        var palette = ResourcePalette.read(save);
        var report = new RailwayLoadReport();
        for (var row : data.getList("Segments", Tag.TAG_COMPOUND))
            report.hasSection(ResourceLocation.tryParse(((CompoundTag) row).getString("FeatureName")));
        for (var graph : data.getList("ExtraData", Tag.TAG_COMPOUND)) {
            var edges = ((CompoundTag) graph).getCompound("Data").getList("EdgeExtraData", Tag.TAG_COMPOUND);
            for (var edge : edges) {
                var fields = ((CompoundTag) edge).getCompound("Data");
                for (var group : fields.getList("BoundaryGroups", Tag.TAG_COMPOUND))
                    report.hasSection(palette.decode(((CompoundTag) group).getInt("Id")));
                for (var payload : fields.getList("Payload", Tag.TAG_COMPOUND))
                    report.payloadType(palette.decode(((CompoundTag) payload).getInt("Id")));
            }
        }
        return report.warning();
    }
}

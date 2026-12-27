package cn.kycraft.lattice.core.ui;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtAccounterException;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.io.*;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.zip.GZIPOutputStream;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Ordered, bounded NBT frames for shared screens. Each attachment owns one receiver in each
 * direction. Route by attachment before accepting parts. Send each frame without interleaving
 * other frames on the same attachment. Reserve the key LatticeFrame in application messages.
 */
public final class SharedFrames {
    /** Maximum compressed bytes per part, leaving room for a serverbound packet envelope. */
    public static final int PART = 24_000;
    private static final int MAX_BYTES = 16 << 20;
    private static final long MAX_NBT = 64L << 20;
    private static final long TIMEOUT = 15_000_000_000L;
    static final String ID = "LatticeFrame";

    private SharedFrames() {}

    /**
     * Encode one immutable message on the sending thread. A small message passes through unchanged.
     * The returned delivery can be reused for multiple viewers of the exact same state.
     * @throws IllegalArgumentException for oversized or reserved data
     */
    public static Frame encode(CompoundTag data) {
        if (data.contains(ID)) throw new IllegalArgumentException("Reserved frame key");
        if (accountedSize(data, MAX_NBT) <= PART / 2) return send -> send.accept(data);
        byte[] bytes;
        try {
            var output = new ByteArrayOutputStream();
            // writeCompressed silently substitutes empty strings for malformed writeUTF input.
            try (var stream = new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(output)))) {
                NbtIo.writeUnnamedTag(data, stream);
            }
            bytes = output.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Shared screen exceeds transport limit");
        return send -> {
            UUID id = UUID.randomUUID();
            for (int offset = 0; offset < bytes.length; offset += PART) {
                var part = new CompoundTag();
                part.putUUID(ID, id);
                part.putInt("Length", bytes.length);
                part.putInt("Offset", offset);
                part.putByteArray("Bytes", Arrays.copyOfRange(bytes, offset, Math.min(bytes.length, offset + PART)));
                send.accept(part);
            }
        };
    }

    // Match the NeoForge 1.21.1 read path before allocating compressed storage or emitting a part.
    // Tag.sizeInBytes() estimates the heap footprint and uses UTF-16 for both names and values.
    static long accountedSize(CompoundTag data, long limit) {
        var budget = NbtAccounter.create(limit);
        try {
            budget.accountBytes(1 + 2 + 4); // unnamed root type, empty UTF name, allocation
            account(data, budget);
            return budget.getUsage();
        } catch (NbtAccounterException e) {
            throw new IllegalArgumentException("Shared screen exceeds NBT limit", e);
        }
    }

    private static void account(Tag tag, NbtAccounter budget) {
        if (tag instanceof CompoundTag compound) {
            budget.pushDepth();
            budget.accountBytes(48 + 2); // compound and end tag
            for (String key : compound.getAllKeys()) {
                budget.accountBytes(2 + 4 + 36); // named type, allocation, map entry
                accountUtf(key, budget);
                account(compound.get(key), budget);
            }
            budget.popDepth();
        } else if (tag instanceof ListTag list) {
            budget.pushDepth();
            budget.accountBytes(37L + 4L * list.size());
            for (Tag child : list) account(child, budget);
            budget.popDepth();
        } else if (tag instanceof StringTag string) {
            budget.accountBytes(36);
            accountUtf(string.getAsString(), budget);
        } else {
            int bytes = tag.sizeInBytes();
            if (bytes < 0) throw new IllegalArgumentException("Invalid NBT size");
            budget.accountBytes(bytes);
        }
    }

    private static void accountUtf(String text, NbtAccounter budget) {
        long before = budget.getUsage();
        budget.readUTF(text);
        if (budget.getUsage() - before - 2 > 65535)
            throw new IllegalArgumentException("NBT key or string exceeds 65535 modified UTF-8 bytes");
    }

    /** A prepared frame. The network layer supplies routing information outside each part. */
    @FunctionalInterface
    public interface Frame {
        /** Emit all parts synchronously in order to a single attachment. Treat emitted tags as read-only. */
        void send(Consumer<CompoundTag> sink);
    }

    /** One game-thread assembler. Memory grows with received bytes and is released on completion or reset. */
    public static final class Receiver {
        private final int limit;
        private final long decodedLimit;
        private UUID transfer, rejected;
        private int length;
        private long start;
        private ArrayList<InputStream> buffer;
        private int received;

        /** Accept server snapshots up to 16 MiB compressed and 64 MiB of accounted NBT. */
        public Receiver() { this(MAX_BYTES, MAX_NBT); }

        /** Set smaller byte limits for client commands. Both limits must be positive and within the defaults. */
        public Receiver(int compressed, long decoded) {
            if (compressed < 1 || compressed > MAX_BYTES || decoded < 1 || decoded > MAX_NBT)
                throw new IllegalArgumentException("Invalid frame limits");
            limit = compressed;
            decodedLimit = decoded;
        }

        /** Drop the current partial message when the attachment closes or changes. */
        public void reset() {
            buffer = null;
            transfer = null;
        }

        /** Check from a game tick. Returns true once for an expired partial transfer, after releasing it. */
        public boolean expire() {
            if (buffer == null || System.nanoTime() - start < TIMEOUT) return false;
            rejected = transfer;
            reset();
            return true;
        }

        /**
         * Accept one ordered part. Returns null until complete. On failure the caller should request
         * a new snapshot or reject the pending command. The caller owns the completed tag.
         * @throws IOException on gaps, mixed transfers, malformed data, timeout or budget overflow
         */
        public CompoundTag accept(CompoundTag part) throws IOException {
            try {
                if (expire()) throw new IOException("Frame timed out");
                if (!part.contains(ID)) {
                    if (buffer != null) throw new IOException("Interrupted frame");
                    accountedSize(part, decodedLimit);
                    return part;
                }
                if (!part.hasUUID(ID) || !part.contains("Offset", Tag.TAG_INT)
                        || !part.contains("Length", Tag.TAG_INT)) throw new IOException("Invalid frame header");
                var id = part.getUUID(ID);
                int offset = part.getInt("Offset");
                // A gap invalidates the whole frame. Its tail must not trigger a resync per part.
                if (id.equals(rejected)) return null;
                int total = part.getInt("Length");
                byte[] chunk = part.getByteArray("Bytes");
                if (total <= 0 || total > limit || offset < 0 || offset >= total
                        || chunk.length != Math.min(PART, total - offset)) throw new IOException("Invalid frame size");
                if (buffer == null) {
                    if (offset != 0) throw new IOException("Missing first part");
                    start = System.nanoTime();
                    transfer = id;
                    length = total;
                    buffer = new ArrayList<>();
                    received = 0;
                }
                if (!id.equals(transfer) || length != total || offset != received)
                    throw new IOException("Frame out of order");
                buffer.add(new ByteArrayInputStream(chunk.clone()));
                received += chunk.length;
                if (received < total) return null;
                try (var input = new SequenceInputStream(Collections.enumeration(buffer))) {
                    reset();
                    return NbtIo.readCompressed(input, NbtAccounter.create(decodedLimit));
                }
            } catch (IOException | RuntimeException failure) {
                rejected = part.hasUUID(ID) ? part.getUUID(ID) : transfer;
                reset();
                throw new IOException("Invalid shared screen frame", failure);
            }
        }
    }
}
